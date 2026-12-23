package com.kiyori.app.ai.shell

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.chat.components.ChatStatisticsFormatter
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.accounts.ManagedCodexOverview
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.ManagedCodexConnectionRecord
import com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun ManagedCodexConnectionRecord.badgeState(defaultId: String?): Pair<String, AccountBadgeStyle> = when {
    logoutPendingRemoteConfirm -> "退出待确认" to AccountBadgeStyle.WARNING
    !authorized -> "已退出" to AccountBadgeStyle.NEUTRAL
    partitionId == defaultId -> "默认账号" to AccountBadgeStyle.SUCCESS
    else -> "已授权" to AccountBadgeStyle.BRAND
}

private fun ManagedCodexConnectionRecord.metadataLine(): String = listOfNotNull(
    displayLabel.takeIf { note.isNotBlank() && it.isNotBlank() },
    workspaceName?.takeIf { it.isNotBlank() },
).joinToString(" · ")

private fun formatCodexQuotaLine(limits: CodexRateLimitSnapshot): String {
    val quotaStatus = when (limits.ordinaryUsageAllowed) {
        true -> "常规额度正常"
        false -> "常规额度已达限额"
        null -> null
    }
    val windowSummaries = listOfNotNull(
        limits.primary?.let { it to true },
        limits.secondary?.let { it to false },
    ).mapNotNull { (window, isPrimary) ->
        val used = window.usedPercent?.takeIf { it in 0.0..100.0 } ?: return@mapNotNull null
        val label = ChatStatisticsFormatter.formatQuotaWindowTitle(window.windowDurationMins, isPrimary)
        val remaining = ChatStatisticsFormatter.formatQuotaPercent((100.0 - used).coerceIn(0.0, 100.0))
        "$label 剩 $remaining"
    }
    val credits = when {
        limits.creditsUnlimited || limits.creditsBalance.equals("unlimited", ignoreCase = true) -> "额外额度无限"
        !limits.creditsBalance.isNullOrBlank() -> "余额 ${limits.creditsBalance}"
        else -> null
    }
    return (listOfNotNull(quotaStatus) + windowSummaries + listOfNotNull(credits)).joinToString(" · ")
}

private fun codexErrorText(code: String): String = when (code) {
    "REMOTE_LOGOUT_UNCONFIRMED" -> "本机已停用，此账号仍需在详情中重试退出。"
    "CODEX_RUNTIME_BUSY" -> "Codex 正在执行任务，请在结束后重试。"
    "CATALOG_REFRESH_FAILED" -> "未能验证模型目录，请检查网络或重新授权。"
    "USER_CANCELLED", "CODEX_LOGIN_CANCELLED" -> "已取消本次登录。"
    "CODEX_UPDATE_REQUIRED" -> "请更新 Codex 配套组件后重试。"
    else -> "连接未完成，请检查配套组件和网络后重试。"
}

@Composable
internal fun CodexAccountsPage(
    onDetail: (String) -> Unit,
    onSettings: () -> Unit,
    onOpenLegacyChatGpt: () -> Unit = {},
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val colors = LocalKiyoriSettingsColors.current
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val owner = assembly.managedCodexOwner
    val overview by owner.overview.collectAsStateWithLifecycle()
    val legacyChatGpt by directory.chatGpt.collectAsStateWithLifecycle()
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val records = overview.directory.records
    val defaultId = overview.directory.defaultId
    val authorizedCount = records.count { it.authorized }
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(diagnostics) { diagnostics.onDetailEntered() }
    val ready = inspection.result.state == RuntimeInstallState.READY &&
        "codex_managed" in inspection.result.supportedCapabilities &&
        inspection.result.issue == null

    val listState = rememberLazyListState()
    LaunchedEffect(overview.activeAttemptId, overview.attemptErrorCode) {
        if (overview.activeAttemptId != null || overview.attemptErrorCode != null) {
            listState.animateScrollToItem(0)
        }
    }

    val (heroStatusText, heroStatusStyle) = when {
        overview.storageFailed -> stringResource(R.string.kiyori_account_connection_status_failed) to AccountBadgeStyle.ERROR
        overview.isBusy || overview.pendingUserCode != null ->
            stringResource(R.string.kiyori_account_connection_status_authorizing) to AccountBadgeStyle.BRAND
        authorizedCount > 0 -> stringResource(R.string.kiyori_account_status_count, authorizedCount) to AccountBadgeStyle.SUCCESS
        records.any { it.logoutPendingRemoteConfirm } ->
            stringResource(R.string.kiyori_account_status_logout_pending) to AccountBadgeStyle.WARNING
        !ready && !inspection.checking ->
            stringResource(R.string.kiyori_account_status_component_required) to AccountBadgeStyle.WARNING
        else -> stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }

    val defaultRecord = records.firstOrNull { it.partitionId == defaultId && it.authorized }
    val heroSubtitle = when {
        defaultRecord != null -> {
            val detail = defaultRecord.workspaceName?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            "默认账号：${defaultRecord.title}$detail"
        }
        else -> "通过 Codex 配套组件完成官方设备码授权，支持多账号隔离分区。"
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_service_codex),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        listState = listState,
    ) {
        item(key = "codex_hero") {
            ConnectedAccountDetailHero(
                painter = painterResource(R.drawable.ic_account_openai),
                iconTone = KiyoriSemanticTone.GREEN,
                title = stringResource(R.string.kiyori_account_service_codex),
                subtitle = heroSubtitle,
                statusText = heroStatusText,
                statusStyle = heroStatusStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (overview.isBusy || inspection.checking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (overview.storageFailed) {
                    Text(
                        text = "无法解密账号目录，请检查设备锁和密钥状态；现有记录未被覆盖。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (failed) {
                    Text(
                        text = "默认账号未保存，请重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                overview.attemptErrorCode?.let { error ->
                    Text(
                        text = codexErrorText(error),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (error == "USER_CANCELLED" || error == "CODEX_LOGIN_CANCELLED") {
                            colors.secondaryText
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        }

        if (overview.pendingUserCode != null || overview.activeAttemptId != null) {
            item(key = "codex_device_code") {
                CodexDeviceCodeCard(
                    state = overview,
                    onCancel = owner::cancelActiveAttempt,
                )
            }
        }

        if (records.isNotEmpty()) {
            item(key = "codex_accounts_list") {
                KiyoriSettingsGroupSection(
                    title = "本机账号（已授权 $authorizedCount）",
                    description = "默认账号仅供新选择使用；已绑定对话会继续使用原账号，切换身份需新建分支。",
                ) {
                    records.forEachIndexed { index, account ->
                        if (index > 0) KiyoriSettingsDivider()
                        val id = account.partitionId
                        val (pillText, pillStyle) = account.badgeState(defaultId)
                        val quotaLine = overview.rateLimitsFor(id)?.let(::formatCodexQuotaLine)?.takeIf { it.isNotBlank() }
                        CodexPartitionAccountRow(
                            title = account.title,
                            metadata = account.metadataLine(),
                            quotaLine = quotaLine,
                            quotaExhausted = overview.rateLimitsFor(id)?.ordinaryUsageAllowed == false,
                            statusText = pillText,
                            statusStyle = pillStyle,
                            canSetDefault = account.authorized && defaultId != id && !overview.isBusy,
                            onSetDefault = {
                                scope.launch {
                                    failed = !runCatching { withContext(Dispatchers.IO) { owner.setDefault(id) } }.isSuccess
                                }
                            },
                            onOpenDetail = { onDetail(id) },
                        )
                    }
                }
            }
        }

        item(key = "codex_actions") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_actions_title),
                description = "",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!ready && !inspection.checking) {
                        Text(
                            text = "尚未检测到就绪的 Codex 配套组件，请先检查组件安装、签名与版本。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                    Button(
                        onClick = {
                            failed = false
                            owner.startDeviceCodeLogin()
                        },
                        enabled = ready && !overview.isBusy && !overview.storageFailed,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (records.isEmpty()) "通过设备码登录 Codex" else "添加 Codex 账号",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    if (!ready && !inspection.checking) {
                        FilledTonalButton(
                            onClick = onSettings,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = "检查 Codex 配套组件",
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        item(key = "codex_related") {
            KiyoriSettingsGroupSection(
                title = "关联配置",
                description = "",
            ) {
                KiyoriSettingsActionRow(
                    title = "Codex 引擎设置",
                    description = "组件自检、默认模型、思考强度与工具权限",
                    icon = Icons.Outlined.Tune,
                    iconTone = KiyoriSemanticTone.GREEN,
                    onClick = onSettings,
                )
                if (legacyChatGpt.registrations.isNotEmpty()) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = "旧版 ChatGPT 套餐授权",
                        description = "仅用于维护或退出历史已绑定对话的旧套餐凭据",
                        icon = Icons.Outlined.History,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        onClick = onOpenLegacyChatGpt,
                    )
                }
            }
        }

        item(key = "codex_footer") {
            KiyoriAccountFooterNote(stringResource(R.string.kiyori_account_isolated_auth_note))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexPartitionAccountRow(
    title: String,
    metadata: String,
    quotaLine: String?,
    quotaExhausted: Boolean,
    statusText: String,
    statusStyle: AccountBadgeStyle,
    canSetDefault: Boolean,
    onSetDefault: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpenDetail)
                .heightIn(min = 68.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title.trim().take(1).uppercase().ifBlank { "C" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSecondaryContainer,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AccountStatusPill(text = statusText, style = statusStyle)
                }
                if (metadata.isNotBlank()) {
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!quotaLine.isNullOrBlank()) {
                    Text(
                        text = quotaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (quotaExhausted) MaterialTheme.colorScheme.error else colors.secondaryText,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(18.dp),
            )
        }
        if (canSetDefault) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 68.dp, end = 12.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onSetDefault) {
                    Text("设为默认账号")
                }
            }
        }
    }
}

@Composable
private fun CodexDeviceCodeCard(
    state: ManagedCodexOverview,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scheme = MaterialTheme.colorScheme
    val code = state.pendingUserCode
    KiyoriSettingsGroupSection(
        title = "设备码授权",
        description = "仅在本人打开的官方页面输入设备码，请勿分享或截图。",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (code != null) {
                var seconds by remember(code) { mutableLongStateOf(0L) }
                var openFailed by remember(code) { mutableStateOf(false) }
                LaunchedEffect(state.activeAttemptId) {
                    do {
                        seconds = ((state.codeDeadlineElapsedMs - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                        delay(1000)
                    } while (seconds > 0)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = scheme.surfaceContainerHighest,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = code,
                                style = MaterialTheme.typography.headlineSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = colors.primaryText,
                            )
                        }
                        Text(
                            text = "剩余 ${seconds / 60} 分 ${seconds % 60} 秒",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = ClipData.newPlainText("Codex Device Code", code).apply {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    description.extras = PersistableBundle().apply {
                                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                    }
                                }
                            }
                            cm?.setPrimaryClip(clip)
                            Toast.makeText(context, "已复制授权码", Toast.LENGTH_SHORT).show()
                        },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("复制授权码", modifier = Modifier.padding(start = 6.dp))
                    }
                    Button(
                        onClick = {
                            openFailed = runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(state.verificationUrl))
                                        .addCategory(Intent.CATEGORY_BROWSABLE)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }.isFailure
                        },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("打开授权页", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                if (openFailed) {
                    SelectionContainer {
                        Text(
                            text = state.verificationUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            } else {
                Text(
                    text = "正在向 Codex 配套组件请求设备授权码…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            if (state.activeAttemptId != null) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("取消本次登录")
                }
            }
        }
    }
}

@Composable
internal fun CodexAccountDetailPage(
    id: String,
    onRemoved: () -> Unit,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val colors = LocalKiyoriSettingsColors.current
    val owner = remember(context) { EngineAssembly.getInstance(context).managedCodexOwner }
    val state by owner.overview.collectAsStateWithLifecycle()
    val rec = state.directory.find(id)
    val scope = rememberCoroutineScope()
    var edit by remember(id) { mutableStateOf(false) }
    var remove by remember(id) { mutableStateOf<Boolean?>(null) }
    var failure by remember(id) { mutableStateOf(false) }

    fun perform(back: Boolean = false, action: suspend () -> Unit) {
        failure = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                if (back) onRemoved()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failure = true
            }
        }
    }

    KiyoriCollapsingSettingsPage(
        title = "Codex 账号详情",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
    ) {
        if (rec == null) {
            item(key = "codex_missing") {
                KiyoriAccountFooterNote("此账号记录已不可用。")
            }
            return@KiyoriCollapsingSettingsPage
        }

        val (pillText, pillStyle) = rec.badgeState(state.directory.defaultId)
        val subtitle = rec.metadataLine().ifBlank { "Codex 独立分区账号" }
        val catalog = state.catalogFor(id)
        val limits = state.rateLimitsFor(id)
        val quotaLine = limits?.let(::formatCodexQuotaLine)?.takeIf { it.isNotBlank() }

        item(key = "codex_detail_hero") {
            ConnectedAccountDetailHero(
                painter = painterResource(R.drawable.ic_account_openai),
                iconTone = KiyoriSemanticTone.GREEN,
                title = rec.title,
                subtitle = subtitle,
                statusText = pillText,
                statusStyle = pillStyle,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                if (state.isBusy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (rec.lastVerifiedAtMillis > 0) {
                    Text(
                        text = "上次授权：${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(rec.lastVerifiedAtMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                catalog?.let {
                    Text(
                        text = "可用模型：${it.models.count { model -> !model.hidden }} 个 · ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.fetchedAtMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                if (quotaLine != null) {
                    Text(
                        text = quotaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (limits?.ordinaryUsageAllowed == false) {
                            MaterialTheme.colorScheme.error
                        } else {
                            colors.secondaryText
                        },
                    )
                }
                if (failure) {
                    Text(
                        text = "操作未完成，请在任务结束后检查连接并重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                state.attemptErrorCode?.let { error ->
                    Text(
                        text = codexErrorText(error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (state.pendingUserCode != null || state.activeAttemptId != null) {
            item(key = "codex_detail_device_code") {
                CodexDeviceCodeCard(
                    state = state,
                    onCancel = owner::cancelActiveAttempt,
                )
            }
        }

        item(key = "codex_detail_actions") {
            KiyoriSettingsGroupSection(
                title = stringResource(R.string.kiyori_account_detail_actions_title),
                description = "",
            ) {
                var hasRow = false
                if (rec.authorized && id != state.directory.defaultId) {
                    KiyoriSettingsActionRow(
                        title = "设为默认账号",
                        description = "新建 Codex 选择时默认使用该分区",
                        icon = Icons.Outlined.CheckCircle,
                        iconTone = KiyoriSemanticTone.GREEN,
                        enabled = !state.isBusy,
                        onClick = { perform { owner.setDefault(id) } },
                    )
                    hasRow = true
                }
                if (hasRow) KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = "编辑本机备注",
                    description = "便于区分个人、团队或不同工作区账号",
                    icon = Icons.Outlined.Edit,
                    iconTone = KiyoriSemanticTone.BLUE,
                    enabled = !state.isBusy,
                    onClick = { edit = true },
                )
                if (rec.authorized) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = if (state.isBusy) "正在检查…" else "检查连接并刷新额度",
                        description = "刷新当前分区的可用模型目录与套餐额度快照",
                        icon = Icons.Outlined.Refresh,
                        iconTone = KiyoriSemanticTone.CYAN,
                        loading = state.isBusy,
                        enabled = !state.isBusy,
                        onClick = { perform { check(owner.checkConnection(id)) } },
                    )
                } else if (!rec.logoutPendingRemoteConfirm) {
                    KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = "重新登录",
                        description = "在新分区完成授权，旧对话不会自动转移",
                        icon = Icons.Outlined.Refresh,
                        iconTone = KiyoriSemanticTone.GREEN,
                        enabled = !state.isBusy,
                        onClick = { if (owner.startDeviceCodeLogin()) onRemoved() },
                    )
                }
            }
        }

        item(key = "codex_detail_danger") {
            KiyoriSettingsGroupSection(
                title = "",
                description = "操作仅影响此分区账号，不会删除本地聊天记录。",
            ) {
                if (rec.authorized || rec.logoutPendingRemoteConfirm) {
                    KiyoriSettingsActionRow(
                        title = if (rec.logoutPendingRemoteConfirm) "重试退出登录" else "退出登录",
                        description = "停用本机分区并通知配套组件退出当前授权",
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        enabled = !state.isBusy,
                        onClick = { remove = false },
                    )
                    KiyoriSettingsDivider()
                }
                KiyoriSettingsActionRow(
                    title = "移除账号",
                    description = "删除本机分区记录与备注，原会话将无法继续发送",
                    icon = Icons.Outlined.DeleteOutline,
                    destructive = true,
                    enabled = !state.isBusy,
                    onClick = { remove = true },
                )
            }
        }
    }

    if (rec != null && edit) {
        AccountLabelDialog(
            initial = rec.note,
            title = "编辑备注",
            allowEmpty = true,
            onDismiss = { edit = false },
        ) { note ->
            edit = false
            perform { owner.rename(id, note) }
        }
    }
    if (rec != null) {
        remove?.let { delete ->
            AccountRemovalDialog(
                remove = delete,
                title = rec.title,
                effect = "原会话将无法继续，配套组件会退出此账号。",
                onDismiss = { remove = null },
            ) {
                remove = null
                perform(back = delete) { check(owner.disconnect(id, delete)) }
            }
        }
    }
}
