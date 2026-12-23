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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.feature.chat.components.ChatStatisticsFormatter
import com.kiyori.integration.ai.accounts.ManagedCodexOverview
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.ManagedCodexConnectionRecord
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun ManagedCodexConnectionRecord.summary(defaultId: String?): String = listOfNotNull(
    when {
        logoutPendingRemoteConfirm -> "退出待确认"
        !authorized -> "已退出"
        partitionId == defaultId -> "默认账号"
        else -> "已授权"
    },
    displayLabel.takeIf { note.isNotBlank() }, workspaceName,
).joinToString(" · ")

@Composable
internal fun CodexAccountsPage(onDetail: (String) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val owner = assembly.managedCodexOwner
    val overview by owner.overview.collectAsStateWithLifecycle()
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val records = overview.directory.records
    val defaultId = overview.directory.defaultId
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(diagnostics) { diagnostics.onDetailEntered() }
    val ready = inspection.result.state == RuntimeInstallState.READY &&
        "codex_managed" in inspection.result.supportedCapabilities && inspection.result.issue == null

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(overview.activeAttemptId, overview.attemptErrorCode) {
        if (overview.activeAttemptId != null || overview.attemptErrorCode != null) listState.scrollToItem(0)
    }
    KiyoriCollapsingSettingsPage(title = "Codex", onBack = navigation.onClick,
        navigationIcon = navigation.icon, listState = listState) {
        item {
            AccountHint("通过配套组件完成设备码授权。默认账号用于新选择，已绑定的对话继续使用原账号。")
            if (overview.storageFailed) AccountHint("无法解密账号目录。请检查设备锁和密钥状态，现有记录未被覆盖。", true)
            if (failed) AccountHint("默认账号未保存，请重试。", true)
            CodexLoginStatus(overview, owner::cancelActiveAttempt)
            if (records.isNotEmpty()) AccountHeading("已授权 ${records.count { it.authorized }} 个账号")
        }
        items(records, key = { it.partitionId }) { account ->
            val id = account.partitionId
            ProductAccountRow(account.title, account.summary(defaultId),
                action = "设为默认".takeIf { account.authorized && defaultId != id && !overview.isBusy },
                onAction = {
                    scope.launch {
                        failed = !runCatching { withContext(Dispatchers.IO) { owner.setDefault(id) } }.isSuccess
                    }
                },
                onDetail = { onDetail(id) },
            )
        }
        item {
            if (!ready && !inspection.checking) AccountHint("请先在引擎设置中检查配套组件的安装、签名和版本。")
            Button(onClick = { failed = false; owner.startDeviceCodeLogin() },
                enabled = ready && !overview.isBusy && !overview.storageFailed,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp)) {
                Text("添加账号")
            }
            KiyoriSettingsGroupSection("", "") {
                KiyoriSettingsActionRow("Codex 引擎设置", "组件检查、默认模型与工具权限", onClick = onSettings)
            }
        }
    }
}

@Composable
private fun CodexLoginStatus(state: ManagedCodexOverview, cancel: () -> Unit) {
    val context = LocalContext.current
    if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
    val code = state.pendingUserCode
    if (code != null) {
        var seconds by remember(code) { mutableLongStateOf(0L) }
        var failed by remember(code) { mutableStateOf(false) }
        LaunchedEffect(state.activeAttemptId) {
            do {
                seconds = ((state.codeDeadlineElapsedMs - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                delay(1000)
            } while (seconds > 0)
        }
        KiyoriSettingsGroupSection("设备码授权", "仅在本人打开的官方页面输入设备码。请勿分享或截图。") {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer { Text(code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace) }
                Text("剩余 ${seconds / 60} 分 ${seconds % 60} 秒", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("复制授权码") }
                    Button(
                        onClick = {
                            failed = runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.verificationUrl))
                                    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.isFailure
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("打开官方授权页") }
                }
                if (failed) SelectionContainer { Text(state.verificationUrl) }
            }
        }
    }
    if (state.activeAttemptId != null) TextButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) {
        Text("取消本次登录")
    }
    state.attemptErrorCode?.let { error ->
        val message = when (error) {
            "REMOTE_LOGOUT_UNCONFIRMED" -> "本机已停用，此账号仍需在详情中重试退出。"
            "CODEX_RUNTIME_BUSY" -> "Codex 正在执行任务，请在结束后重试。"
            "CATALOG_REFRESH_FAILED" -> "未能验证模型目录，请检查网络或重新授权。"
            "USER_CANCELLED", "CODEX_LOGIN_CANCELLED" -> "已取消本次登录。"
            "CODEX_UPDATE_REQUIRED" -> "请更新 Codex 配套组件。"
            else -> "连接未完成，请检查配套组件和网络后重试。"
        }
        AccountHint(message)
    }
}

@Composable
internal fun CodexAccountDetailPage(id: String, onRemoved: () -> Unit) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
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
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failure = true }
        }
    }
    KiyoriCollapsingSettingsPage(title = "账号详情", onBack = navigation.onClick, navigationIcon = navigation.icon) {
        if (rec == null) {
            item { AccountHint("此账号已不可用。") }
            return@KiyoriCollapsingSettingsPage
        }
        item {
            AccountHeading(rec.title)
            AccountHint(rec.summary(state.directory.defaultId))
            if (rec.lastVerifiedAtMillis > 0) AccountHint("授权时间  " +
                DateFormat.getDateTimeInstance().format(Date(rec.lastVerifiedAtMillis)))
            state.catalogFor(id)?.let { catalog ->
                AccountHint("可用模型  ${catalog.models.count { !it.hidden }} · " +
                    DateFormat.getTimeInstance().format(Date(catalog.fetchedAtMillis)))
            }
            state.rateLimitsFor(id)?.let { limits ->
                val quotaStatus = when (limits.ordinaryUsageAllowed) {
                    true -> "常规额度：正常"
                    false -> "常规额度：已达限额"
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
                    limits.creditsUnlimited || limits.creditsBalance.equals("unlimited", ignoreCase = true) -> "额外额度：无限"
                    !limits.creditsBalance.isNullOrBlank() -> "余额：${limits.creditsBalance}"
                    else -> null
                }
                val line = (listOfNotNull(quotaStatus) + windowSummaries + listOfNotNull(credits)).joinToString(" · ")
                if (line.isNotBlank()) {
                    AccountHint(line, error = limits.ordinaryUsageAllowed == false)
                }
            }
            if (failure) AccountHint("操作未完成，请在任务结束后检查连接并重试。", true)
            CodexLoginStatus(state, owner::cancelActiveAttempt)
            KiyoriSettingsGroupSection("", "") {
                if (rec.authorized && id != state.directory.defaultId) {
                    KiyoriSettingsActionRow("设为默认账号", enabled = !state.isBusy) { perform { owner.setDefault(id) } }
                    KiyoriSettingsDivider()
                }
                KiyoriSettingsActionRow("编辑备注", enabled = !state.isBusy) { edit = true }
                KiyoriSettingsDivider()
                if (rec.authorized) {
                    KiyoriSettingsActionRow("检查连接", "刷新模型与额度", enabled = !state.isBusy) {
                        perform { check(owner.checkConnection(id)) }
                    }
                } else if (!rec.logoutPendingRemoteConfirm) {
                    KiyoriSettingsActionRow("重新登录", "在新分区授权，旧对话不会转移", enabled = !state.isBusy) {
                        if (owner.startDeviceCodeLogin()) onRemoved()
                    }
                }
            }
            KiyoriSettingsGroupSection("", "操作仅涉及此账号，不会删除本地聊天记录。") {
                if (rec.authorized || rec.logoutPendingRemoteConfirm) {
                    KiyoriSettingsActionRow(if (rec.logoutPendingRemoteConfirm) "重试退出" else "退出登录",
                        enabled = !state.isBusy) { remove = false }
                    KiyoriSettingsDivider()
                }
                KiyoriSettingsActionRow("移除账号", destructive = true, enabled = !state.isBusy) { remove = true }
            }
        }
    }
    if (rec != null && edit) AccountLabelDialog(rec.note, "编辑备注", true, { edit = false }) { note ->
        edit = false
        perform { owner.rename(id, note) }
    }
    if (rec != null) remove?.let { delete ->
        AccountRemovalDialog(delete, rec.title, "原会话将无法继续，配套组件会退出此账号。", { remove = null }) {
            remove = null
            perform(back = delete) { check(owner.disconnect(id, delete)) }
        }
    }
}
