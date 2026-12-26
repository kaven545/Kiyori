package com.kiyori.ui.components.accounts

import androidx.compose.runtime.staticCompositionLocalOf
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository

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

internal fun interface AccountSiteOpener {
    fun open(site: AccountSite)
}

internal val LocalAccountWeb = staticCompositionLocalOf<AccountSiteOpener?> { null }
