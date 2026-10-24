package com.kiyori.app.ai.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriSettingsSearchTest {
    @Test fun `local generation models and download source are searchable in toolbox settings`() {
        val catalog = buildKiyoriSettingsSearchCatalog { "resource-$it" }
        for (query in listOf("Anima", "Harem", "NPU", "天玑 9400", "模型库")) {
            val result = searchKiyoriSettings(catalog, query).single { it.id == "toolbox.anima.models" }
            assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.ANIMA_MODELS), result.target)
            assertEquals("设置 › 工具箱 › 本地生图", result.path)
        }
    }
    @Test fun `speech converters are unique toolbox results and wakeup stays with the assistant`() {
        val catalog = buildKiyoriSettingsSearchCatalog { "resource-$it" }
        for (entry in kiyoriToolboxSpeechSettings) {
            val results = catalog.filter { it.target == KiyoriSettingsSearchTarget.Detail(entry.detail) }
            assertEquals(1, results.size)
            assertEquals("设置 › 工具箱 › 语音转换", results.single().path)
            val alias = entry.keywords.substringBefore(' ')
            assertEquals(results, searchKiyoriSettings(catalog, alias))
        }
        assertTrue(catalog.single {
            it.target == KiyoriSettingsSearchTarget.Detail(com.kiyori.capability.settings.navigation.KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS)
        }.path.contains("AI 助手"))
    }
    @Test fun `removed global document settings cannot be reached through search`() {
        val catalog = buildKiyoriSettingsSearchCatalog { "resource-$it" }
        assertTrue(catalog.none { it.id == "toolbox.documents" || it.id.startsWith("documents.") })
        assertTrue(searchKiyoriSettings(catalog, "文档工作台").isEmpty())
    }
    @Test fun `catalog covers existing directories and all targets are real settings pages`() {
        val catalog = buildKiyoriSettingsSearchCatalog { "resource-$it" }
        assertEquals(catalog.size, catalog.map { it.id }.distinct().size)
        assertEquals(kiyoriSettingsHomeGroups.flatten().size, catalog.count { it.id.startsWith("home.") })
        assertEquals(kiyoriAiAssistantSettingsGroups.sumOf { it.entries.size }, catalog.count { it.id.startsWith("ai.") })
        assertEquals(kiyoriBrowserSettingsGroups.sumOf { it.entries.size }, catalog.count { it.id.startsWith("browser.") })
        assertTrue(catalog.all { it.title.isNotBlank() && it.path.isNotBlank() })
        val bangumi = searchKiyoriSettings(catalog,"Bangumi").first()
        assertEquals("account.bangumi",bangumi.id)
        assertEquals("设置 › 我的账号",bangumi.path)
        assertTrue(searchKiyoriSettings(catalog,"追番 令牌").any { it.id == "account.bangumi" })
        assertTrue(catalog.filter { it.target is KiyoriSettingsSearchTarget.Page }.all {
            (it.target as KiyoriSettingsSearchTarget.Page).route !in listOf(KiyoriSettingsRoute.HOME, KiyoriSettingsRoute.SEARCH, KiyoriSettingsRoute.SCANNER)
        })
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER),
            searchKiyoriSettings(catalog, "网站密码管理").first().target)
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.MUSIC), searchKiyoriSettings(catalog, "歌词字号").first().target)
    }

    private fun entry(id: String, title: String, path: String = "设置", description: String = "", keywords: String = "") =
        KiyoriSettingsSearchEntry(id, title, path, description, KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.BROWSER), keywords)

    @Test fun `matches multiple words across path and title and ignores case`() {
        val rows = listOf(entry("a", "允许用户脚本", "设置 › 网页浏览器"), entry("b", "模型 API", keywords = "API Key"))
        assertEquals(listOf("a"), searchKiyoriSettings(rows, " 浏览器   脚本 ").map { it.id })
        assertEquals(listOf("b"), searchKiyoriSettings(rows, "api KEY").map { it.id })
        assertTrue(searchKiyoriSettings(rows, "浏览器 模型").isEmpty())
    }

    @Test fun `ranks exact title before prefix and description with stable ties`() {
        val rows = listOf(entry("description", "界面", description = "主题设置"), entry("prefix", "主题与外观"),
            entry("exact", "主题"), entry("tie", "主题与颜色"))
        assertEquals(listOf("exact", "prefix", "tie", "description"), searchKiyoriSettings(rows, "主题").map { it.id })
        assertTrue(searchKiyoriSettings(rows, " \t").isEmpty())
        assertTrue(searchKiyoriSettings(rows, "不存在").isEmpty())
    }
}
