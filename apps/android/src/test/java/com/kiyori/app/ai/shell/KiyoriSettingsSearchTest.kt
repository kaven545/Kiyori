package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import org.junit.Assert.*
import org.junit.Test

class KiyoriSettingsSearchTest {
    private val resolve: (Int) -> String = { "resource-$it" }
    private val settingsRoot = resolve(R.string.settings_title)
    private val toolboxRoot = resolve(R.string.toolbox)

    @Test fun `assistant catalog covers all 21 top rows plus deep field anchors and shares global aliases`() {
        val assistant = assistantSettingsCatalog(resolve)
        val global = buildKiyoriSettingsSearchCatalog(resolve)
        assertEquals(assistant, global.filter { it.id.startsWith("ai.") })
        assertTrue(assistant.size >= allAgentSettingsRows.size)
        assertEquals(assistant.size, assistant.map { it.id }.distinct().size)
        assertTrue(assistantSearchResults(assistant, "   ").isEmpty())
        assertTrue(assistantSearchResults(assistant, "MNN Tasker").isEmpty())

        val lookups = listOf(
            "  mnn  下载 " to KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.MODEL_CONFIG),
            "codex" to KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.ENGINE_MANAGEMENT),
            "控屏模型" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.FUNCTIONAL_CONFIG,
                KiyoriSettingsAnchor.FUNCTIONAL_UI_CONTROLLER,
            ),
            "请求上限" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.KIYORI_AGENT_SETTINGS,
                KiyoriSettingsAnchor.KIYORI_REQUEST_LIMIT,
            ),
            "折叠工具" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.CHAT_STYLE_SETTINGS,
                KiyoriSettingsAnchor.STYLE_TOOL_COLLAPSE,
            ),
            "Hook 超时" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.EXTENSIONS_PACKAGES,
                KiyoriSettingsAnchor.EXTENSION_RUN_PARAMS,
            ),
            "后台保活" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS,
                KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE,
            ),
            "搜索 Key" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.ENV_VARIABLES_SETTINGS,
                KiyoriSettingsAnchor.ENV_SEARCH_GROUP,
            ),
            "云端嵌入" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.MEMORY_SETTINGS,
                KiyoriSettingsAnchor.MEMORY_CLOUD_EMBEDDING,
            ),
            "subagent" to KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.SUBAGENT_SETTINGS,
                KiyoriSettingsAnchor.SUBAGENT_LIMITS,
            ),
            "tasker" to KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.EXTERNAL_HTTP_CHAT_SETTINGS),
        )
        lookups.forEach { (query, expectedTarget) ->
            val results = assistantSearchResults(assistant, query)
            assertTrue(
                "query='$query' should hit $expectedTarget, got ${results.map { it.target }}",
                results.any { it.target == expectedTarget },
            )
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

    @Test fun `speech converters converge under unified voice center and wakeup stays searchable`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val voicePath = "$settingsRoot › ${resolve(R.string.ks_speech)}"
        for (entry in kiyoriToolboxSpeechSettings) {
            val results = catalog.filter { it.target == KiyoriSettingsSearchTarget.Detail(entry.detail) }
            assertEquals(1, results.size)
            assertEquals(voicePath, results.single().path)
            val alias = entry.keywords.substringBefore(' ')
            assertTrue(searchKiyoriSettings(catalog, alias).any { it.target == KiyoriSettingsSearchTarget.Detail(entry.detail) })
        }
        assertTrue(catalog.single {
            it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS)
        }.path.contains(resolve(R.string.agent_settings_title)))
    }

    @Test fun `removed global document settings cannot be reached through search`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        assertTrue(catalog.none { it.id == "toolbox.documents" || it.id.startsWith("documents.") })
        assertTrue(searchKiyoriSettings(catalog, "文档工作台").isEmpty())
    }

    @Test fun `catalog covers existing directories and all targets are real settings pages`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        assertEquals(catalog.size, catalog.map { it.id }.distinct().size)
        assertEquals(13, catalog.count { it.id.startsWith("home.") })
        assertTrue(catalog.count { it.id.startsWith("ai.") } >= allAgentSettingsRows.size)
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
        assertEquals(
            KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER),
            searchKiyoriSettings(catalog, "网站密码管理").first().target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.MUSIC),
            searchKiyoriSettings(catalog, "歌词字号").first().target,
        )
    }

    @Test fun `all agent entries expose searchable keywords and legacy GlobalDisplay controls route to real new owners`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val aiEntries = catalog.filter { it.id.startsWith("ai.") }
        assertTrue(aiEntries.all { it.keywords.isNotBlank() })
        assertTrue(searchKiyoriSettings(catalog, "selfie").any {
            it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.WAIFU_MODE_SETTINGS)
        })
        assertTrue(searchKiyoriSettings(catalog, "麦克风").any {
            it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS)
        })
        assertTrue(searchKiyoriSettings(catalog, "artifact storage").any {
            it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS)
        })
        assertTrue(searchKiyoriSettings(catalog, "KernelSU").any {
            it.target == KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.TOOL_PERMISSION,
                KiyoriSettingsAnchor.PERMISSION_ROOT,
            )
        })
        assertTrue(searchKiyoriSettings(catalog, "虚拟屏幕").any {
            it.target == KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS,
                KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY,
            )
        })
        assertTrue(searchKiyoriSettings(catalog, "帧率").any {
            it.id == "display.fps" &&
                it.target == KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS)
        })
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
        val rows = listOf(
            entry("description", "界面", description = "主题设置"),
            entry("prefix", "主题与外观"),
            entry("exact", "主题"),
            entry("tie", "主题与颜色"),
        )
        assertEquals(listOf("exact", "prefix", "tie", "description"), searchKiyoriSettings(rows, "主题").map { it.id })
        assertTrue(searchKiyoriSettings(rows, " \t").isEmpty())
        assertTrue(searchKiyoriSettings(rows, "不存在").isEmpty())
    }
}
