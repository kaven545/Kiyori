package com.kiyori.ui.components.accounts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Context.copyLoginSecret(label: String, value: String): Boolean = runCatching {
    val clip = ClipData.newPlainText(label, value)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    requireNotNull(getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
}.isSuccess

internal data class LoginBrowser(val pkg: String, val label: String, val tabs: Boolean) {
    fun intent(url: String): Intent {
        val uri = Uri.parse(url)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
        require(isExternalBrowser(pkg))
        // 固定所选包，避免默认浏览器为 Kiyori 时 ACTION_VIEW 再次路由回当前 Activity。
        return Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg).apply {
            // Custom Tabs 的公开会话标记。没有预热会话时传空 Binder，使用浏览器自身的返回按钮。
            if (tabs) putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        }
    }
}

internal fun isExternalBrowser(pkg: String) = pkg.isNotBlank() && pkg != "com.kiyori" && pkg != "com.kiyori.clone"

@Suppress("DEPRECATION")
internal fun Context.loginBrowsers(): List<LoginBrowser> {
    val pm = packageManager
    // 查询不含授权参数的通用 HTTPS 地址，不把一次性链接广播给系统候选列表。
    val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/")).addCategory(Intent.CATEGORY_BROWSABLE)
    val providers = pm.queryIntentServices(Intent("android.support.customtabs.action.CustomTabsService"), 0)
        .mapNotNull { it.serviceInfo?.packageName }.toSet()
    return pm.queryIntentActivities(probe, PackageManager.MATCH_ALL or PackageManager.GET_RESOLVED_FILTER)
        .mapNotNull { result ->
            val entry = result.activityInfo ?: return@mapNotNull null
            val pkg = entry.packageName
            val filter = result.filter ?: return@mapNotNull null
            val generic = filter.countDataAuthorities() == 0 ||
                (0 until filter.countDataAuthorities()).any { filter.getDataAuthority(it).host == "*" }
            if (!isExternalBrowser(pkg) || pkg == packageName || !entry.exported || !entry.enabled ||
                !entry.applicationInfo.enabled || !generic) return@mapNotNull null
            LoginBrowser(pkg, entry.applicationInfo.loadLabel(pm).toString(), pkg in providers)
        }
        .distinctBy { it.pkg }
        .sortedWith(compareByDescending<LoginBrowser> { it.tabs }.thenBy { it.label })
}

/** 先选浏览器，再创建有期限的一次性 OAuth 请求。取消选择不启动账号任务。 */
@Composable
internal fun rememberBrowserChoice(): ((LoginBrowser) -> Unit) -> Unit {
    var pending by remember { mutableStateOf<((LoginBrowser) -> Unit)?>(null) }
    pending?.let { action ->
        LoginBrowserPicker(onDismiss = { pending = null }, onSelect = { browser ->
            pending = null
            action(browser)
        })
    }
    return { action -> pending = action }
}

@Composable
internal fun LoginBrowserPicker(
    onDismiss: () -> Unit,
    onSelect: (LoginBrowser) -> Unit,
    onCopyLink: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    var browsers by remember { mutableStateOf<List<LoginBrowser>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(revision) {
        failed = false
        browsers = null
        browsers = try { withContext(Dispatchers.IO) { context.loginBrowsers() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: RuntimeException) { failed = true; emptyList() }
    }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择授权浏览器") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("选择你信任的浏览器。完成授权后关闭网页或返回 Kiyori，默认浏览器不会改变。")
                val options = browsers
                when {
                    options == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    options.isEmpty() -> {
                        Text(if (failed) "无法读取浏览器列表，请重新检测。" else
                            "未找到可用的外部浏览器。请启用或安装支持 HTTPS 的浏览器，再重新检测。",
                            color = MaterialTheme.colorScheme.error)
                        OutlinedButton({ revision++ }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                            Text("重新检测")
                        }
                    }
                    else -> options.forEach { browser ->
                        OutlinedButton({ onSelect(browser) }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(browser.label, style = MaterialTheme.typography.titleSmall)
                                Text(browser.pkg, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (onCopyLink != null) {
                    Text("授权链接仅限本人使用，请勿转发。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onCopyLink) { Text("复制授权链接") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("返回") } },
    )
}
