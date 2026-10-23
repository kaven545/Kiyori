package com.kiyori.feature.browser

import com.kiyori.runtime.browser.browser.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 仅显式私有配置启用；使用合成公开文本验证与 UI 共用的多批次/长节点生产链。 */
class BrowserTranslationPageLiveTest {
    @Test fun `explicit deepseek page verification completes long nodes and independent languages`() = runBlocking {
        val path = System.getenv("KIYORI_BROWSER_TRANSLATION_LIVE_CONFIG")
        assumeTrue(!path.isNullOrBlank())
        val key = JSONObject(File(requireNotNull(path)).readText()).getJSONObject("DEEPSEEK").getString("key")
        val provider = BrowserTranslationProvider.DEEPSEEK
        val config = BrowserTranslationConfig(provider, provider.endpoint, key, model = "deepseek-flash", source = "auto", target = "zh-Hans")
        val article = "The public library opens every morning. Readers can search the catalog, save a bookmark, and find books about science and history. "
        val nodes = List(24) { "nav-$it" to listOf("Home", "Bookmarks", "History", "Downloads", "Settings", "Search")[it % 6] } +
            List(8) { "paragraph-$it" to "Section ${it + 1}. $article" } + listOf("long" to article.repeat(21))
        val output = mutableMapOf<String, String>()
        val client = BrowserTranslationClient()
        var calls = 0
        runBrowserTranslationBatches(nodes,
            translate = { calls++; client.translate(config, it) },
            apply = { values -> values.forEach { (id, text) -> check(output.put(id, text) == null) } }, progress = { _, _ -> })
        assertEquals(nodes.map { it.first }.toSet(), output.keys)
        assertTrue(output.getValue("long").any { it.code in 0x4e00..0x9fff })
        assertTrue(calls >= 3)
        val reverse = client.translate(config.copy(source = "zh-Hans", target = "en"), listOf("图书馆每天早晨开放。读者可以查找书籍，保存书签，查看历史记录。"))
        assertTrue(reverse.single().contains("library", ignoreCase = true))
        val report = File(requireNotNull(System.getenv("KIYORI_BROWSER_TRANSLATION_PAGE_REPORT")))
        check(!report.exists())
        report.writeText(JSONObject().put("provider", "DEEPSEEK").put("model", config.model).put("nodes", nodes.size)
            .put("sourceCharacters", nodes.sumOf { it.second.length }).put("batches", calls).put("translatedNodes", output.size)
            .put("languages", JSONArray(listOf("auto→zh-Hans", "zh-Hans→en"))).put("success", true).toString(2) + "\n")
    }
}
