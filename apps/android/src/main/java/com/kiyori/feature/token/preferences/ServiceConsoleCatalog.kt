package com.kiyori.feature.token.preferences

import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import java.net.URI
import java.util.Locale

/** 同一官网的旧登录页、不同栏目和翻译仍属于一个服务商；不删除或重写用户配置。 */
internal fun serviceConsoleIdentity(config: UrlConfig): String =
    URI(config.signInUrl.trim()).let { uri ->
        val port = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        "${uri.scheme.lowercase(Locale.ROOT)}://${uri.host.lowercase(Locale.ROOT)}:$port"
    }

internal fun serviceConsoleOptions(custom: UrlConfig?, presets: List<UrlConfig>): List<UrlConfig> {
    val identity = custom?.let(::serviceConsoleIdentity)
    // 自定义栏目优先投影，原预设仍由目录保存，不按易变的标题或完整对象判重。
    return listOfNotNull(custom) + presets.filter { serviceConsoleIdentity(it) != identity }
}

/** 只定义公开入口，不读取 API Key，不接管模型配置或各站登录状态。 */
internal val serviceConsolePresets: List<UrlConfig> = listOf(
    console("DeepSeek", "https://platform.deepseek.com/api_keys",
        "API 密钥" to "https://platform.deepseek.com/api_keys", "用量" to "https://platform.deepseek.com/usage",
        "充值" to "https://platform.deepseek.com/top_up", "文档" to "https://api-docs.deepseek.com/"),
    console("智谱", "https://bigmodel.cn/usercenter/proj-mgmt/apikeys",
        "API 密钥" to "https://bigmodel.cn/usercenter/proj-mgmt/apikeys", "控制台" to "https://bigmodel.cn/console/overview",
        "文档" to "https://docs.bigmodel.cn/"),
    console("火山方舟", "https://console.volcengine.com/ark/region:cn-beijing/apiKey",
        "API 密钥" to "https://console.volcengine.com/ark/region:cn-beijing/apiKey",
        "控制台" to "https://console.volcengine.com/ark/region:cn-beijing/overview",
        "文档" to "https://www.volcengine.com/docs/82379"),
    console("硅基流动", "https://cloud.siliconflow.cn/account/ak",
        "API 密钥" to "https://cloud.siliconflow.cn/account/ak", "模型" to "https://cloud.siliconflow.cn/models",
        "用量" to "https://cloud.siliconflow.cn/bills", "文档" to "https://docs.siliconflow.cn/"),
    console("阿里云百炼", "https://bailian.console.aliyun.com/",
        "控制台" to "https://bailian.console.aliyun.com/", "文档" to "https://help.aliyun.com/zh/model-studio/"),
    console("月之暗面", "https://platform.moonshot.cn/console/api-keys",
        "API 密钥" to "https://platform.moonshot.cn/console/api-keys", "控制台" to "https://platform.moonshot.cn/console/",
        "文档" to "https://platform.moonshot.cn/docs/"),
    console("OpenAI", "https://platform.openai.com/api-keys",
        "API keys" to "https://platform.openai.com/api-keys", "Usage" to "https://platform.openai.com/usage",
        "Billing" to "https://platform.openai.com/settings/organization/billing/overview", "Docs" to "https://platform.openai.com/docs/"),
    console("Anthropic", "https://console.anthropic.com/settings/keys",
        "API keys" to "https://console.anthropic.com/settings/keys", "Console" to "https://console.anthropic.com/",
        "Docs" to "https://docs.anthropic.com/"),
    console("Google AI", "https://aistudio.google.com/apikey",
        "API keys" to "https://aistudio.google.com/apikey", "AI Studio" to "https://aistudio.google.com/",
        "Docs" to "https://ai.google.dev/"),
)

private fun console(name: String, landing: String, vararg tabs: Pair<String, String>) =
    UrlConfig(name, landing, tabs.map { TabConfig(it.first, it.second) })
