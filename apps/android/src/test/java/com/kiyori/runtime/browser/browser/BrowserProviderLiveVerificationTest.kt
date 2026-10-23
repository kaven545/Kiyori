package com.kiyori.runtime.browser.browser

import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 只在当前用户授权并显式传入本机私有配置路径时执行；CI 不访问真实服务。 */
class BrowserProviderLiveVerificationTest {
    @Test fun `explicitly authorized providers complete actual production requests`() = runBlocking {
        val path = System.getenv("KIYORI_BROWSER_TRANSLATION_LIVE_CONFIG")
        assumeTrue("Live provider validation requires an explicitly supplied private config", !path.isNullOrBlank())
        val input = JSONObject(File(requireNotNull(path)).readText())
        val reports = org.json.JSONArray()
        for (name in listOf("BAIDU", "DEEPSEEK")) {
            val provider = BrowserTranslationProvider.valueOf(name)
            val json = input.getJSONObject(name)
            val config = BrowserTranslationConfig(provider, provider.endpoint, json.getString("key"), appId = json.optString("appId"),
                model = if (provider == BrowserTranslationProvider.DEEPSEEK) "deepseek-flash" else "", source = "en", target = "zh-Hans")
            val translated = BrowserTranslationClient().translate(config, listOf("Hello, world!", "Save the page and open bookmarks."))
            assertEquals(2, translated.size)
            assertTrue("Expected translated Chinese content from $name", translated.all { text -> text.any { it.code in 0x4e00..0x9fff } })
            reports.put(JSONObject().put("provider", name).put("endpoint", provider.endpoint).put("model", config.model)
                .put("translated", org.json.JSONArray(translated)).put("success", true))
        }
        // 仅固定公开测试文本及非敏感元数据进入本地旁车，不复制请求头、签名或凭据。
        val report = File(requireNotNull(System.getenv("KIYORI_BROWSER_TRANSLATION_LIVE_REPORT")))
        check(!report.exists()) { "Live verification reports must not overwrite existing evidence" }
        report.writeText(JSONObject().put("providers", reports).toString(2) + "\n")
    }
}
