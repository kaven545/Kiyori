package com.kiyori.app.ai.navigation

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.kiyori.capability.browser.presentation.KiyoriBrowserExitPresentation
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.feature.browser.appshell.KiyoriBrowserHome
import com.kiyori.runtime.browser.presentation.BrowserPresentationCoordinator

/** 普通标签只接收公开入口。带有 state、授权码或回调的 URL 不能进入共享历史与恢复快照。 */
internal class AccountSite private constructor(val url: String) {
    companion object {
        val DOUBAO = AccountSite("https://www.doubao.com/chat/")
        val BILIBILI = AccountSite("https://www.bilibili.com/")
        val BGM = AccountSite("https://bgm.tv/")
        val BANGUMI = AccountSite("https://bangumi.tv/")
        val CHII = AccountSite("https://chii.in/")
        val NEXT_BGM = AccountSite("https://next.bgm.tv/")
        val BGM_TOKEN = AccountSite("https://next.bgm.tv/demo/access-token")
        val GITHUB = AccountSite("https://github.com/login/device")
        val CODEX = AccountSite("https://auth.openai.com/codex/device")
        val USAGE = AccountSite("https://chatgpt.com/settings/usage")

        // 云端账号中心只使用仓库已校验的根地址，禁止用调用方提供的回调地址打开普通标签。
        fun portal(owner: KiyoriAccountRepository) = owner.originUrl?.let { AccountSite(it) }

        val entries = listOf(DOUBAO, BILIBILI, BGM, BANGUMI, CHII, NEXT_BGM, BGM_TOKEN, GITHUB, CODEX, USAGE)
        fun forUrl(url: String) = requireNotNull(entries.singleOrNull { it.url == url })
    }
}

/** 生命周期跟随发起操作的页面。浏览器层挂起表单交互，不改变设置栈、账号任务或 Dialog 的身份。 */
internal class AccountWeb {
    private val tabs = mutableMapOf<AccountSite, String>()
    var page by mutableStateOf<AccountSite?>(null)
        private set
    var resuming = false
        private set
    private var last by mutableStateOf<AccountSite?>(null)
    val ownsBrowser get() = last != null

    fun open(site: AccountSite) {
        resuming = false
        last = site
        page = site
    }

    fun resume(activeId: String?): Boolean {
        val site = last ?: return false
        if (activeId == null || activeId != tabs[site]) return false
        resuming = true
        page = site
        return true
    }

    fun attached(site: AccountSite, sessionId: String) { tabs[site] = sessionId }
    fun tab(site: AccountSite) = tabs[site]
    fun minimize(activeId: String?) {
        if (activeId != null) last?.let { tabs[it] = activeId }
        page = null
    }
    fun close() {
        tabs.clear()
        last = null
        page = null
    }
}

internal val LocalAccountWeb = staticCompositionLocalOf<AccountWeb?> { null }

@Composable
internal fun AccountWebLayer(web: AccountWeb) {
    val page = web.page ?: return
    val context = LocalContext.current
    val coordinator = remember(context) { BrowserPresentationCoordinator.getInstance(context.applicationContext) }
    var pending by remember(page) { mutableStateOf(page.url.takeUnless { web.resuming }) }
    val minimize = { web.minimize(coordinator.activeSessionId()) }
    // 独立前台窗口覆盖仍在等待的账号对话框，返回后原焦点、滚动位置和用户输入都在。
    Dialog(
        onDismissRequest = minimize,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
        ),
    ) {
        KiyoriBrowserHome(
            onExitBrowser = minimize,
            onCloseBrowser = web::close,
            onOpenAiDialogue = { minimize(); showLoginNavigationHint(context) },
            onAskAiAboutText = { minimize(); showLoginNavigationHint(context) },
            onOpenSettingsHome = { showLoginNavigationHint(context) },
            onOpenDownloadSettings = { showLoginNavigationHint(context) },
            pendingForegroundUrl = pending,
            onPendingForegroundUrlHandled = { pending = null },
            exitPresentation = KiyoriBrowserExitPresentation.MINIMIZED_INDICATOR,
            systemBackEnabled = true,
            modifier = Modifier.fillMaxSize(),
            onForegroundNavigation = {
                try {
                    web.attached(page, coordinator.openAccountSite(page.url, web.tab(page)))
                } catch (_: RuntimeException) {
                    web.close()
                    Toast.makeText(context, "登录网页未能打开，请返回重试", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

private fun showLoginNavigationHint(context: Context) {
    Toast.makeText(context, "请先返回账号页面，再切换功能", Toast.LENGTH_SHORT).show()
}
