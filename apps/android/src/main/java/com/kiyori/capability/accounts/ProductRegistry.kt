package com.kiyori.capability.accounts

/** Platform labels group entries. Only a runtime registration can make an engine selectable. */
internal enum class AccountPlatform(val title: String) {
    GOOGLE("Google"), OPENAI("OpenAI"), DEEPSEEK("DeepSeek"),
}

internal enum class AccountProduct(
    val platform: AccountPlatform,
    val title: String,
    val purpose: String,
    val webHost: String? = null,
) {
    GEMINI(AccountPlatform.GOOGLE, "Gemini", "网页会话", "gemini.google.com"),
    ANTIGRAVITY(AccountPlatform.GOOGLE, "Antigravity", "客户端授权"),
    CHATGPT(AccountPlatform.OPENAI, "ChatGPT", "网页会话", "chatgpt.com"),
    CODEX(AccountPlatform.OPENAI, "Codex", "客户端授权"),
    DEEPSEEK_CHAT(AccountPlatform.DEEPSEEK, "DeepSeek Chat", "网页会话", "chat.deepseek.com"),
    HARNESS(AccountPlatform.DEEPSEEK, "DeepSeek Harness", "本机运行时"),
}

internal object ProductRegistry {
    val groups = AccountProduct.entries.groupBy { it.platform }
    fun web(id: String) = AccountProduct.entries.firstOrNull { it.name == id && it.webHost != null }
}
