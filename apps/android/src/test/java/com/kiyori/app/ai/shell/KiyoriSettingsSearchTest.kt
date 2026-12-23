package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriSettingsSearchTest {
    private val resolve: (Int) -> String = { "resource-$it" }
    private val settingsRoot = resolve(R.string.settings_title)
    private val toolboxRoot = resolve(R.string.toolbox)

    @Test fun `assistant catalog has one entry per destination and shares global search aliases`() {
        val assistant = assistantSettingsCatalog(resolve)
        val global = buildKiyoriSettingsSearchCatalog(resolve)
        assertEquals(assistant, global.filter { it.id.startsWith("ai.") })
        assertEquals(13, assistant.size)
        assertEquals(assistant.size, assistant.map { it.target }.distinct().size)
        assertEquals(KiyoriAiAssistantSettingsAction.entries.map(::assistantSearchId).toSet(), assistant.map { it.id }.toSet())
        assertTrue(assistantSearchResults(assistant, "   ").isEmpty())
        assertTrue(assistantSearchResults(assistant, "MNN Tasker").isEmpty())
        val lookups = mapOf(
            "  mnn  下载 " to KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG,
            "codex 引擎管理" to KiyoriAiAssistantSettingsAction.OPEN_ENGINE_MANAGEMENT,
            "自动附加" to KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS,
            "角色卡 标签市场" to KiyoriAiAssistantSettingsAction.OPEN_MODEL_PROMPTS,
            "自定义表情" to KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE,
            "subagent" to KiyoriAiAssistantSettingsAction.OPEN_CONTEXT_SUMMARY,
            "单项规则" to KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS,
            "tasker" to KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT,
        )
        lookups.forEach { (query, destination) ->
            assertEquals(query, destination, assistantSearchResults(assistant, query).single().action)
        }
    }

    @Test fun `reader and generation actions launch the selected owner`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val targets = ToolSettingsDestination.entries
        assertEquals(targets.size, targets.map { it.id }.distinct().size)
        for (destination in targets) {
            val entry = searchKiyoriSettings(catalog, destination.aliases.substringBefore(' '))
                .single { it.id == "toolbox.${destination.id}" }
            assertEquals(KiyoriSettingsSearchTarget.Tool(destination), entry.target)
        }
    }

    @Test fun `every organizer opens its own panel from search`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        assertEquals(ToolboxPanel.entries.size, ToolboxPanel.entries.map { it.route }.distinct().size)
        ToolboxPanel.entries.forEach { panel ->
            val row = searchKiyoriSettings(catalog, panel.aliases.substringBefore(' '))
                .single { it.id == "toolbox.panel.${panel.name}" }
            assertEquals(KiyoriSettingsSearchTarget.Page(panel.route), row.target)
        }
    }

    @Test fun `local generation models and download source are searchable in toolbox settings`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        for (query in listOf("Anima", "Harem", "NPU", "天玑 9400", "模型库")) {
            val result = searchKiyoriSettings(catalog, query).single { it.id == "toolbox.anima.models" }
            assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.ANIMA_MODELS), result.target)
            assertEquals("$settingsRoot › $toolboxRoot › ${resolve(R.string.ks_creation)}", result.path)
        }
    }
    @Test fun `speech converters are unique toolbox results and wakeup stays with the assistant`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        for (entry in kiyoriToolboxSpeechSettings) {
            val results = catalog.filter { it.target == KiyoriSettingsSearchTarget.Detail(entry.detail) }
            assertEquals(1, results.size)
            assertEquals("$settingsRoot › $toolboxRoot › ${resolve(R.string.ks_speech)}", results.single().path)
            val alias = entry.keywords.substringBefore(' ')
            assertEquals(results, searchKiyoriSettings(catalog, alias))
        }
        assertTrue(catalog.single {
            it.target == KiyoriSettingsSearchTarget.Detail(com.kiyori.capability.settings.navigation.KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS)
        }.path.contains(resolve(R.string.kiyori_ai_settings_title)))
    }
    @Test fun `removed global document settings cannot be reached through search`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        assertTrue(catalog.none { it.id == "toolbox.documents" || it.id.startsWith("documents.") })
        assertTrue(searchKiyoriSettings(catalog, "文档工作台").isEmpty())
    }
    @Test fun `catalog covers existing directories and all targets are real settings pages`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        assertEquals(catalog.size, catalog.map { it.id }.distinct().size)
        assertEquals(kiyoriSettingsHomeGroups.flatten().size, catalog.count { it.id.startsWith("home.") })
        assertEquals(kiyoriAiAssistantSettingsGroups.sumOf { it.entries.size }, catalog.count { it.id.startsWith("ai.") })
        assertEquals(kiyoriBrowserSettingsGroups.sumOf { it.entries.size }, catalog.count { it.id.startsWith("browser.") })
        assertTrue(catalog.all { it.title.isNotBlank() && it.path.isNotBlank() })
        val accountRoot = "$settingsRoot › ${resolve(R.string.kiyori_account_settings_title)}"
        val kiyoriPath = "$accountRoot › ${resolve(R.string.kiyori_account_title)}"
        val accessPath = "$kiyoriPath › ${resolve(R.string.kiyori_account_access_group)}"
        val securityPath = "$kiyoriPath › ${resolve(R.string.kiyori_account_security_group)}"
        val bangumi = searchKiyoriSettings(catalog, "追番 令牌").single { it.id == "account.bangumi" }
        assertEquals(accountRoot, bangumi.path)
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL),
            bangumi.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_DETAIL),
            catalog.single { it.id == "account.kiyori" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
            catalog.single { it.id == "account.kiyori.access" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL),
            catalog.single { it.id == "account.bilibili" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL),
            catalog.single { it.id == "account.doubao" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL),
            catalog.single { it.id == "account.github" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
            catalog.single { it.id == "account.kiyori.security" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.CODEX_ACCOUNTS),
            catalog.single { it.id == "account.codex" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT),
            catalog.single { it.id == "account.antigravity" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL),
            catalog.single { it.id == "account.deepseek" }.target,
        )
        assertTrue(catalog.none { it.id in setOf("account.google", "account.chatgpt", "account.gemini.web", "account.chatgpt.web", "account.deepseek.web") })
        assertEquals(accessPath, catalog.single { it.id == "account.kiyori.devices" }.path)
        assertEquals(securityPath, catalog.single { it.id == "account.kiyori.activity" }.path)
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
            catalog.single { it.id == "account.kiyori.devices" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
            catalog.single { it.id == "account.kiyori.email" }.target,
        )
        assertTrue(catalog.filter { it.target is KiyoriSettingsSearchTarget.Page }.all {
            (it.target as KiyoriSettingsSearchTarget.Page).route !in listOf(KiyoriSettingsRoute.HOME, KiyoriSettingsRoute.SEARCH, KiyoriSettingsRoute.SCANNER)
        })
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER),
            searchKiyoriSettings(catalog, "网站密码管理").first().target)
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.MUSIC), searchKiyoriSettings(catalog, "歌词字号").first().target)
    }

    @Test fun `all ai assistant entries expose bilingual keywords`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val aiEntries = catalog.filter { it.id.startsWith("ai.") }
        assertEquals(kiyoriAiAssistantSettingsGroups.sumOf { it.entries.size }, aiEntries.size)
        assertTrue(aiEntries.all { it.keywords.isNotBlank() })
        assertTrue(searchKiyoriSettings(catalog, "selfie").any { it.id == "ai.${KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE}" })
        assertTrue(searchKiyoriSettings(catalog, "麦克风").any { it.id == "ai.${KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS}" })
        assertTrue(searchKiyoriSettings(catalog, "artifact storage").any {
            it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS)
        })
        assertTrue(searchKiyoriSettings(catalog, "KernelSU").none { it.id.startsWith("ai.") })
    }

    @Test fun `global display controls are searchable through existing detail target`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val target = KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS)
        for (query in listOf("虚拟屏幕", "Shizuku", "后台保活", "KernelSU", "ToolPkg")) {
            // 同一关键词也可能命中权限页等其它合法入口；这里确认显示与排版页内定位项可被搜到。
            val result =
                searchKiyoriSettings(catalog, query).firstOrNull {
                    it.target == target && it.id.startsWith("display.")
                }
            assertNotNull("query=$query should locate GlobalDisplay control", result)
            assertEquals(
                "$settingsRoot › ${resolve(R.string.kiyori_appearance_settings_title)} › " +
                    resolve(R.string.kiyori_appearance_settings_group_display_title),
                result!!.path,
            )
        }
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
