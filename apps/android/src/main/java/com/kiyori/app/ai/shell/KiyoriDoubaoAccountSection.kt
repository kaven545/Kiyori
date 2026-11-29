package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.mutateDoubaoAccount
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.SettingsTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriDoubaoAccountSection() {
    val context = LocalContext.current
    val repository = remember(context) { DoubaoAccountRepository.getInstance(context) }
    val account by repository.account.collectAsState()
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 凭据只保留在当前输入会话，禁止 SavedState、rememberSaveable 或剪贴板回显。
    var cookie by remember { mutableStateOf("") }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { mutateDoubaoAccount(repository, block) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message?.takeIf { it.length < 140 && !it.contains("http", true) } ?: "豆包账号操作失败，请检查网络后重试" }
            finally { busy = false }
        }
    }
    LaunchedEffect(repository) { action { repository.load() } }
    KiyoriSettingsGroupSection(title = "豆包账号", description = "语音转文字与文字转语音共用登录态，凭据仅在本机加密保存。") {
        KiyoriSettingsRow(
            title = account?.name ?: "登录豆包",
            description = if (account == null) "Cookie 登录，或一键读取 Kiyori 浏览器登录态" else "已保存登录态 · 点击切换或更新账号",
            kind = KiyoriSettingsRowKind.NAVIGATION,
            icon = Icons.Outlined.RecordVoiceOver,
            iconTone = KiyoriSemanticTone.CYAN,
            value = if (account == null) "未连接" else "已连接",
            enabled = !busy,
            onClick = { dialog = true; error = null },
        )
        if (account != null) {
            Text(
                text = "上次验证：${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(account!!.verifiedAt))}",
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = { action { repository.credential()?.let { repository.login(it) } } },
                    enabled = !busy,
                ) { Text(if (busy) "正在验证…" else "重新验证登录") }
                TextButton(
                    onClick = { remove = true },
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("移除本地账号") }
            }
        }
        error?.let { message ->
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            if (account == null) {
                TextButton(
                    onClick = { remove = true },
                    enabled = !busy,
                    modifier = Modifier.padding(horizontal = 10.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("清除无法读取的本地账号") }
            }
        }
    }
    if (dialog) KiyoriAlertDialog(onDismissRequest = { if (!busy) { dialog = false; cookie = "" } }, title = { Text("登录豆包") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("登录态仅用于豆包官网的账号验证、语音识别和语音合成。网页接口受账号额度及官网规则限制。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = !busy, onClick = { action { repository.importBrowser(); cookie = ""; dialog = false } }) { Text("一键读取浏览器并登录") }
            TextButton(enabled = !busy, onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.doubao.com/chat/"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    dialog = false; cookie = ""
                } catch (failure: Exception) { error = "无法打开浏览器，请从浏览器首页访问豆包" }
            }) { Text("打开 Kiyori 浏览器登录豆包") }
            Text("请使用 Kiyori 普通浏览模式登录后返回一键读取；不会访问无痕模式、外部浏览器或其他应用的 Cookie。", style = MaterialTheme.typography.bodySmall)
            SettingsTextField(title = "粘贴完整 Cookie（包含 sessionid）", value = cookie,
                onValueChange = { if (it.length <= 32768) cookie = it }, enabled = !busy, visualTransformation = PasswordVisualTransformation())
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(onClick = { action { repository.login(cookie); cookie = ""; dialog = false } }, enabled = !busy && cookie.isNotBlank()) { Text("验证并登录") } },
        dismissButton = { TextButton(onClick = { dialog = false; cookie = "" }, enabled = !busy) { Text("关闭") } })
    if (remove) KiyoriAlertDialog(onDismissRequest = { remove = false }, title = { Text("移除本地豆包账号？") }, text = { Text("删除本机加密凭据，语音转文字恢复未登录时的游客入口。不会退出浏览器网页。") },
        confirmButton = { TextButton(onClick = { remove = false; action { repository.logout() } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除") } }, dismissButton = { TextButton(onClick = { remove = false }) { Text("取消") } })
}
