package com.kiyori.app.ai.shell

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.app.ai.navigation.LocalAntigravityOpenedFromChat
import com.kiyori.app.ai.navigation.LoginBrowserPicker
import com.kiyori.app.ai.navigation.copyLoginSecret
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.AntigravityOverview
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AntigravityOverview.badge get() = when {
    report.busy -> AccountBadgeStyle.BRAND
    failed -> AccountBadgeStyle.ERROR
    connected -> AccountBadgeStyle.SUCCESS
    else -> AccountBadgeStyle.NEUTRAL
}

@Composable
internal fun AntigravityAccountRow(onClick: () -> Unit) {
    val state by AntigravityAccountOwner.get(LocalContext.current).overview.collectAsStateWithLifecycle()
    KiyoriAccountDirectoryRow(
        title = "Antigravity", subtitle = "使用 Google 账号登录官方运行时",
        icon = Icons.Outlined.RocketLaunch, iconTone = KiyoriSemanticTone.PURPLE,
        statusText = state.summary, statusStyle = state.badge, onClick = onClick,
    )
}

@Composable
internal fun AntigravityAccountPage(onTools: () -> Unit = {}) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val openedFromChat = LocalAntigravityOpenedFromChat.current
    val colors = LocalKiyoriSettingsColors.current
    val owner = remember(context) { AntigravityAccountOwner.get(context) }
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val activeRuns by assembly.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val hasActiveAntigravityTurn = activeRuns.values.any {
        it.engineId == EngineId.ANTIGRAVITY.value && !it.phase.isTerminal
    }
    val componentCheck = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode != Activity.RESULT_CANCELED) owner.componentChecked(it.resultCode == Activity.RESULT_OK)
    }
    val state by owner.overview.collectAsStateWithLifecycle()
    val report = state.report
    val login = report[Step.LOGIN]
    var minimized by remember(report.url) { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var checksExpanded by remember(state.failed) { mutableStateOf(state.failed) }
    var networkExpanded by remember { mutableStateOf(false) }
    var copied by remember(state) { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(owner) {
        if (!state.report.busy && state.checkedAtMillis == null) {
            owner.start(Operation.CHECK)
        }
    }

    val passedCount = Step.entries.count { report[it].result == Result.PASSED }
    val persistencePendingOnly = passedCount == 3 &&
        report[Step.NATIVE].result == Result.PASSED &&
        report[Step.ACP].result == Result.PASSED &&
        report[Step.LOGIN].result == Result.PASSED &&
        report[Step.PERSISTENCE].result == Result.ACTION

    val chatCapabilityValue = when {
        report.busy -> "检查中"
        state.failure != null -> "待检查"
        !state.connected -> "登录后可用"
        !state.sessionServiceSupported -> "需更新配套组件"
        state.catalogLoading -> "读取模型中"
        state.hasUsableCatalog -> "可选择模型"
        state.catalogError != null -> "模型读取异常"
        else -> "可读取模型"
    }

    val chatCapabilityNote = when {
        state.failure != null -> state.failure
        report.busy && report.url == null -> report.checks.values.firstOrNull { it.result == Result.RUNNING }?.detail
        !state.connected -> "登录后可查看当前 Google 账号支持的模型，并使用 Antigravity 对话。"
        !state.sessionServiceSupported -> "此配套组件仅支持账号检查，更新配套组件后可使用对话功能。"
        state.hasUsableCatalog -> "支持原生搜索与生图 · 使用 Google 账号额度（${state.catalog?.models?.size ?: 0} 个模型）"
        state.catalogError != null -> state.catalogError
        else -> "支持原生搜索与生图 · 使用 Google 账号额度"
    }

    KiyoriCollapsingSettingsPage(
        title = "Antigravity",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
    ) {
        item(key = "antigravity_account") {
            ConnectedAccountDetailHero(
                icon = Icons.Outlined.RocketLaunch,
                iconTone = KiyoriSemanticTone.PURPLE,
                title = "Google 账号",
                subtitle = "凭据由本机 Antigravity 管理",
                statusText = state.summary,
                statusStyle = state.badge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if ((report.busy && report.url == null) || state.catalogLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "对话能力",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = chatCapabilityValue,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            state.hasValidSessionIdentity && state.catalogError == null -> MaterialTheme.colorScheme.primary
                            state.failed || state.catalogError != null -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }

                if (!chatCapabilityNote.isNullOrBlank()) {
                    Text(
                        text = chatCapabilityNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.failed) MaterialTheme.colorScheme.error else colors.secondaryText,
                    )
                }

                // Single primary CTA per viewport (strict visual hierarchy)
                when {
                    report.busy && report.url != null -> {
                        Button(
                            onClick = { minimized = false },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text("继续 Google 授权")
                        }
                        TextButton(onClick = owner::cancel) { Text("取消登录") }
                    }
                    report.busy -> {
                        TextButton(onClick = owner::cancel) { Text("取消检查") }
                    }
                    state.canCheckComponent -> {
                        Button(
                            onClick = { owner.openComponentCheck { componentCheck.launch(it) } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text("启动配套组件并复查")
                        }
                    }
                    state.failure == null && (report.canLogin || login.result == Result.FAILED) -> {
                        Button(
                            onClick = { owner.start(Operation.LOGIN) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text(if (login.result == Result.FAILED) "重试 Google 登录" else "使用 Google 账号登录")
                        }
                    }
                    state.hasValidSessionIdentity && openedFromChat -> {
                        Button(
                            onClick = navigation.onClick,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text("返回选择模型")
                        }
                    }
                    state.hasValidSessionIdentity && !openedFromChat -> {
                        Text(
                            text = "可在对话底部的模型菜单中选择 Antigravity。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }
        }

        if (state.hasValidSessionIdentity) {
            item(key = "antigravity_settings") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card, color = colors.cardBackground,
                ) {
                    com.kiyori.ui.engines.AntigravitySettings(assembly, state, onTools)
                }
            }
            item(key = "antigravity_quota") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card, color = colors.cardBackground,
                ) {
                    com.kiyori.ui.engines.AntigravityQuotaPanel(owner, state.registrationId, state.grantEpoch, hasActiveAntigravityTurn || state.catalogLoading)
                }
            }
        }

        item(key = "antigravity_diagnostics") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    // Row 1: Account & Component Checks (collapsed by default on pass, auto-expanded on fail)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { checksExpanded = !checksExpanded }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "账号与组件检查",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        val checkBadge = when {
                            report.busy -> "检查中"
                            passedCount == Step.entries.size -> "${Step.entries.size}/${Step.entries.size} 通过"
                            persistencePendingOnly -> "3 项通过 · 冷启动待复查"
                            state.failed -> "$passedCount/${Step.entries.size} · 需检查"
                            else -> "$passedCount/${Step.entries.size}"
                        }
                        Text(
                            text = checkBadge,
                            style = MaterialTheme.typography.labelLarge,
                            color = when {
                                passedCount == Step.entries.size -> MaterialTheme.colorScheme.primary
                                state.failed -> MaterialTheme.colorScheme.error
                                else -> colors.secondaryText
                            },
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (checksExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (checksExpanded) "收起检查详情" else "展开检查详情",
                            tint = colors.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    if (checksExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = state.component,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            for (step in Step.entries) {
                                val check = report[step]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(step.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Text(
                                        text = check.result.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = when (check.result) {
                                            Result.FAILED -> MaterialTheme.colorScheme.error
                                            Result.PASSED -> MaterialTheme.colorScheme.primary
                                            else -> colors.secondaryText
                                        },
                                    )
                                }
                                if (check.detail.isNotBlank()) {
                                    Text(
                                        text = check.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (check.result == Result.FAILED) MaterialTheme.colorScheme.error else colors.secondaryText,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("对话会话服务", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    text = if (state.sessionServiceSupported) "已支持" else "需更新配套组件",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (state.sessionServiceSupported) MaterialTheme.colorScheme.primary else colors.secondaryText,
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    // Row 2: Structured Network Path Diagnostics
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { networkExpanded = !networkExpanded }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "网络路径",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        val obs = state.proxyObservation
                        Text(
                            text = obs.statusBadge,
                            style = MaterialTheme.typography.labelLarge,
                            color = when {
                                obs.hasSuccess && !obs.hasFailure -> MaterialTheme.colorScheme.primary
                                !obs.hasSuccess && obs.hasFailure -> MaterialTheme.colorScheme.error
                                else -> colors.secondaryText
                            },
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (networkExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (networkExpanded) "收起网络详情" else "展开网络详情",
                            tint = colors.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    if (networkExpanded) {
                        val obs = state.proxyObservation
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "网络策略：跟随内置浏览器",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            Text(
                                text = obs.formatSummary(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            obs.formatDetailLines().forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                )
                            }
                            Text(
                                text = "Google 授权网页使用所选浏览器的网络；CLI 凭据交换与会话遵循 Kiyori 内置浏览器路由。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    // Let diagnostics wrap instead of squeezing the timestamp to a single glyph.
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        val checkedLabel = state.checkedAtMillis?.let { ts ->
                            "上次检查 ${timeFormatter.format(Date(ts))}"
                        } ?: "尚未检查"
                        Text(
                            text = checkedLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        if (checksExpanded || networkExpanded) {
                            TextButton(
                                onClick = {
                                    context.copyPlainTextToClipboard("Antigravity", state.diagnostic())
                                    copied = true
                                },
                            ) {
                                Text(if (copied) "已复制" else "复制诊断")
                            }
                        }
                        if (state.hasValidSessionIdentity && !report.busy && !state.catalogLoading) {
                            TextButton(enabled = !hasActiveAntigravityTurn, onClick = { owner.refreshCatalog(forceRefresh = true) }) {
                                Text("刷新模型")
                            }
                        }
                        TextButton(
                            enabled = !report.busy && !hasActiveAntigravityTurn,
                            onClick = { owner.start(Operation.CHECK) },
                        ) {
                            Text("重新检查")
                        }
                    }
                }
            }
        }

        if (state.connected && !report.busy) {
            item(key = "antigravity_account_actions") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "账号操作",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.secondaryText,
                    )
                    TextButton(
                        onClick = { confirmLogout = true },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Text("退出登录", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    report.url?.let { link -> AuthorizationDialog(link, owner, minimized) { minimized = true } }
    if (confirmLogout) {
        KiyoriConfirmDialog(
            title = if (hasActiveAntigravityTurn) "当前有任务正在运行" else "退出 Antigravity 登录？",
            message = if (hasActiveAntigravityTurn) {
                "请先停止当前正在执行的 Antigravity 对话任务，再退出登录。"
            } else {
                "将退出此配套组件中的 Google 账号，已绑定的 Antigravity 历史对话会保留为只读，不影响其他账号与应用。"
            },
            confirmText = if (hasActiveAntigravityTurn) "知道了" else "退出登录",
            destructive = !hasActiveAntigravityTurn,
            onConfirm = {
                confirmLogout = false
                if (!hasActiveAntigravityTurn) {
                    owner.start(Operation.LOGOUT)
                }
            },
            onDismiss = { confirmLogout = false },
        )
    }
}

@Composable
private fun AuthorizationDialog(link: String, owner: AntigravityAccountOwner, minimized: Boolean, onMinimize: () -> Unit) {
    val context = LocalContext.current
    var code by remember(link) { mutableStateOf("") }
    var picking by remember(link) { mutableStateOf(false) }
    var message by remember(link) { mutableStateOf<String?>(null) }
    var opened by remember(link) { mutableStateOf(false) }
    if (minimized) return
    KiyoriAlertDialog(
        title = { Text("Google 授权") },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false),
        onDismissRequest = onMinimize,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (opened) "已打开授权网页，完成授权后复制一次性授权码并粘贴到下方。授权限时 15 分钟。"
                    else "在 Google 页面完成授权，复制一次性授权码后返回。授权限时 15 分钟。",
                )
                OutlinedButton({ picking = true }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                    Text(if (opened) "重新打开授权网页" else "打开 Google 授权网页")
                }
                Text(
                    "网页使用所选浏览器的网络，凭据交换跟随 Kiyori 内置浏览器路由。",
                    style = MaterialTheme.typography.bodySmall,
                )
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.trim().take(4096) },
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text(
                            if (code.isNotEmpty() && !LoginInput.validCode(code)) "请只粘贴授权码，不要粘贴网址"
                            else "仅限本人使用，请勿分享",
                        )
                    },
                    label = { Text("一次性授权码") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = code.isNotEmpty() && !LoginInput.validCode(code),
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { owner.submit(code); code = "" },
                shape = KiyoriUiShapes.control,
                enabled = LoginInput.validCode(code),
            ) {
                Text("提交并验证")
            }
        },
        dismissButton = { TextButton(onMinimize) { Text("稍后继续") } },
    )
    if (picking) LoginBrowserPicker(
        onDismiss = { picking = false },
        onSelect = { browser ->
            picking = false
            message = try {
                require(LoginInput.challenge(link) == link)
                context.startActivity(browser.intent(link))
                opened = true
                null
            } catch (_: RuntimeException) {
                "授权页打开失败，请重新选择浏览器"
            }
        },
        onCopyLink = {
            picking = false
            message = if (context.copyLoginSecret("Google 授权链接", link)) {
                opened = true
                "链接已复制，请在可信浏览器中打开"
            } else {
                "无法复制，请重新选择浏览器"
            }
        },
    )
}
