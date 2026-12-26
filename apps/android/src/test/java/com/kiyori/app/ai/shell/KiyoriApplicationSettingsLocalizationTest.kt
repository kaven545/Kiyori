package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 界面 / 数据管理 / 账号使用资源标题，并保持 7 套翻译完整。 */
class KiyoriApplicationSettingsLocalizationTest {
    private val locales =
        listOf(
            "values",
            "values-en",
            "values-es",
            "values-id",
            "values-ko",
            "values-ms",
            "values-pt-rBR",
        )

    private val accountLocales =
        listOf(
            "values",
            "values-en",
            "values-es",
            "values-id",
            "values-ko",
            "values-ms",
            "values-pt",
        )

    private val accountCenterKeys =
        listOf(
            "kiyori_account_status_signed_out",
            "kiyori_account_access_summary",
            "kiyori_account_security_summary",
            "kiyori_account_signed_out_required",
            "kiyori_account_open_detail",
            "kiyori_account_provider_github",
            "kiyori_account_provider_bilibili",
            "kiyori_account_provider_doubao",
            "kiyori_account_provider_bangumi",
            "kiyori_account_provider_github_desc",
            "kiyori_account_provider_bilibili_desc",
            "kiyori_account_provider_doubao_desc",
            "kiyori_account_provider_bangumi_desc",
            "kiyori_account_provider_bangumi_sign_in",
            "kiyori_account_provider_bangumi_manage",
            "kiyori_account_provider_github_sign_in",
            "kiyori_account_provider_bilibili_sign_in",
            "kiyori_account_provider_doubao_sign_in",
            "kiyori_account_provider_manage_account",
            "kiyori_account_connection_status_loading",
            "kiyori_account_connection_status_failed",
            "kiyori_account_connection_status_authorizing",
            "kiyori_account_connection_status_waiting_browser",
            "kiyori_account_connection_status_connected",
            "kiyori_account_connection_status_reauth",
            "kiyori_account_connection_status_disconnected",
            "kiyori_account_connection_status_verifying",
            "kiyori_account_detail_actions_title",
            "kiyori_account_detail_about_title",
            "kiyori_account_detail_local_note",
            "kiyori_account_detail_bangumi_note",
            "kiyori_account_group_ai_cloud",
            "kiyori_account_provider_google",
            "kiyori_account_provider_chatgpt",
            "kiyori_account_provider_deepseek",
            "kiyori_account_status_plan_granted",
            "kiyori_account_status_identity_only",
            "kiyori_account_status_api_only",
            "kiyori_account_detail_model_count",
            "kiyori_account_other_platforms",
            "kiyori_account_group_ai_engines",
            "kiyori_account_group_app_services",
            "kiyori_account_service_codex",
            "kiyori_account_service_deepseek_harness",
            "kiyori_account_service_doubao",
            "kiyori_account_service_github",
            "kiyori_account_service_bilibili",
            "kiyori_account_service_bangumi",
            "kiyori_account_service_codex_desc",
            "kiyori_account_service_deepseek_desc",
            "kiyori_account_service_doubao_desc",
            "kiyori_account_service_github_desc",
            "kiyori_account_service_bilibili_desc",
            "kiyori_account_service_bangumi_desc",
            "kiyori_account_status_count",
            "kiyori_account_status_logout_pending",
            "kiyori_account_status_unpaired",
            "kiyori_account_status_pending_login",
            "kiyori_account_status_api_short",
            "kiyori_account_isolated_auth_note",
        )

    private val expectedKeys = listOf(
        "kiyori_account_settings_title",
        "kiyori_appearance_settings_title",
        "kiyori_appearance_settings_group_appearance_title",
        "kiyori_appearance_settings_group_appearance_desc",
        "kiyori_appearance_settings_language_title",
        "kiyori_appearance_settings_language_desc",
        "kiyori_appearance_settings_theme_title",
        "kiyori_appearance_settings_theme_desc",
        "kiyori_appearance_settings_group_display_title",
        "kiyori_appearance_settings_group_display_desc",
        "kiyori_appearance_settings_global_display_title",
        "kiyori_appearance_settings_global_display_desc",
        "kiyori_appearance_settings_layout_title",
        "kiyori_appearance_settings_layout_desc",
        "kiyori_appearance_summary_follow_system",
        "kiyori_appearance_summary_dark",
        "kiyori_appearance_summary_light",
        "kiyori_appearance_summary_bubble",
        "kiyori_appearance_summary_classic",
        "kiyori_data_settings_title",
        "kiyori_data_settings_group_backup_title",
        "kiyori_data_settings_group_backup_desc",
        "kiyori_data_settings_backup_title",
        "kiyori_data_settings_backup_desc",
        "kiyori_data_settings_chat_group_title",
        "kiyori_data_settings_chat_group_desc",
        "kiyori_data_settings_chat_history_title",
        "kiyori_data_settings_chat_history_desc",
        "kiyori_data_settings_chat_count",
        "kiyori_ai_settings_listening",
        "kiyori_ai_settings_no_chat_model",
        "kiyori_ai_settings_model_summary",
        "kiyori_appearance_quick_theme",
        "kiyori_appearance_quick_theme_desc",
        "kiyori_data_settings_overview",
        "kiyori_data_settings_overview_counts",
        "kiyori_data_settings_overview_snapshot",
        "kiyori_data_settings_local_backups",
    )

    @Test
    fun `appearance data and account copy is complete in all seven locales`() {
        val parsed = locales.associateWith { locale -> readStrings(locale) }
        val placeholders = Regex("%\\d+\\$[sd]")
        fun arguments(text: String) = placeholders.findAll(text).map { it.value }.sorted().toList()
        for ((locale, strings) in parsed) {
            for (key in expectedKeys) {
                val value = strings[key]
                assertTrue("$locale missing string resource $key", !value.isNullOrBlank())
                assertEquals(
                    "$locale changed format arguments for $key",
                    arguments(parsed.getValue("values").getValue(key)),
                    arguments(strings.getValue(key)),
                )
            }
            val chatCount = strings.getValue("kiyori_data_settings_chat_count")
            assertEquals(
                "$locale chat count must keep exactly one %1\$d placeholder",
                listOf("%1\$d"),
                Regex("%\\d+\\$[sd]").findAll(chatCount).map { it.value }.toList(),
            )
        }
        val chinese = parsed.getValue("values")
        assertEquals("界面", chinese["kiyori_appearance_settings_title"])
        assertEquals("数据管理", chinese["kiyori_data_settings_title"])
        assertEquals("账号", chinese["kiyori_account_settings_title"])
        assertEquals("%1\$d 条对话", chinese["kiyori_data_settings_chat_count"])
        assertEquals("跟随系统", chinese["kiyori_appearance_summary_follow_system"])
        assertTrue(
            "translations must not reuse the Chinese copy",
            locales.filterNot { it == "values" }.all { locale ->
                val translated = parsed.getValue(locale)
                translated["kiyori_appearance_settings_title"] != "界面定制" &&
                    translated["kiyori_appearance_settings_title"] != "界面" &&
                    translated["kiyori_data_settings_title"] != "数据管理" &&
                    translated["kiyori_account_settings_title"] != "账号"
            },
        )
    }

    @Test
    fun `application settings pages contain no hardcoded Chinese UI copy`() {
        val source = repositoryFile(SETTINGS_PAGES_SOURCE).readText()
        assertFalse(
            "KiyoriApplicationSettingsPages.kt still contains raw Chinese text",
            Regex("[\\u4e00-\\u9fff]").containsMatchIn(source),
        )
        assertTrue(source.contains("@StringRes val titleRes: Int"))
        assertTrue(source.contains("@StringRes val descriptionRes: Int"))
        assertTrue(source.contains("internal val KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE_RES"))
        assertTrue(source.contains("internal val KIYORI_DATA_SETTINGS_PAGE_TITLE_RES"))
        assertTrue(source.contains("stringResource(R.string.kiyori_appearance_settings_title)"))
        assertTrue(source.contains("stringResource(KIYORI_DATA_SETTINGS_PAGE_TITLE_RES)"))
        assertTrue(source.contains("stringResource(KIYORI_ACCOUNT_SETTINGS_PAGE_TITLE_RES)"))
        assertTrue(source.contains("val visibleChatCount = chatHistories.count { !it.isSubagent }"))
        assertTrue(source.contains("stringResource(R.string.kiyori_data_settings_chat_count, visibleChatCount)"))
    }

    @Test
    fun `account center copy is complete in all seven account resource locales`() {
        val parsed = accountLocales.associateWith { locale -> readStrings(locale, "kiyori_account.xml") }
        for ((locale, strings) in parsed) {
            for (key in accountCenterKeys) {
                val value = strings[key]
                assertTrue("$locale missing account resource $key", !value.isNullOrBlank())
            }
        }
        assertTrue(
            "translated account copy must not reuse Chinese",
            accountLocales.filterNot { it == "values" }.all { locale ->
                accountCenterKeys.none { key ->
                    Regex("[\\u4e00-\\u9fff]").containsMatchIn(parsed.getValue(locale).getValue(key))
                }
            },
        )
        listOf(
            ACCOUNT_CENTER_UI_SOURCE,
            ACCOUNT_CENTER_PAGES_SOURCE,
            CONNECTED_ACCOUNT_SCREENS_SOURCE,
        ).forEach { path ->
            val source = repositoryFile(path).readText()
            assertFalse(
                "$path must not contain raw Chinese UI copy",
                Regex("[\\u4e00-\\u9fff]").containsMatchIn(source),
            )
        }
    }

    @Test
    fun `search catalog resolves appearance data and account path segments from resources`() {
        val resolve: (Int) -> String = { resourceId -> "resource-$resourceId" }
        val catalog = buildKiyoriSettingsSearchCatalog(resolve)
        val root = resolve(R.string.settings_title)
        val appearanceRoot = resolve(R.string.kiyori_appearance_settings_title)
        val accountRoot = resolve(R.string.kiyori_account_settings_title)

        val globalFont =
            catalog.single { entry ->
                entry.id == "appearance.${KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT}"
            }
        assertEquals(resolve(R.string.appearance_row_global_font), globalFont.title)
        assertEquals(resolve(R.string.appearance_row_global_font_desc), globalFont.description)
        assertEquals(
            "$root › $appearanceRoot › ${resolve(R.string.appearance_group_text_lang)}",
            globalFont.path,
        )

        val chatHistory =
            catalog.single { entry ->
                entry.id == "data.${KiyoriDataSettingsAction.OPEN_CHAT_HISTORY}"
            }
        assertEquals(resolve(R.string.kiyori_data_settings_chat_history_title), chatHistory.title)
        assertEquals(resolve(R.string.kiyori_data_settings_chat_history_desc), chatHistory.description)
        assertEquals(
            "$root › ${resolve(R.string.kiyori_data_settings_title)} › " +
                resolve(R.string.kiyori_data_settings_chat_group_title),
            chatHistory.path,
        )

        val displayEntries = catalog.filter { entry -> entry.id.startsWith("display.") }
        assertTrue(displayEntries.isNotEmpty())
        displayEntries.forEach { entry ->
            assertEquals(
                "$root › $appearanceRoot › " +
                    resolve(R.string.appearance_group_display_motion),
                entry.path,
            )
        }

        val accountEntries = catalog.filter { entry -> entry.id.startsWith("account.") }
        assertTrue(accountEntries.isNotEmpty())
        accountEntries.forEach { entry ->
            assertTrue(
                "account path ${entry.id}=${entry.path} must stay under its account page",
                entry.path == "$root › $accountRoot" ||
                    entry.path.startsWith("$root › $accountRoot › "),
            )
        }
        assertTrue(accountEntries.map { it.target }.distinct().size >= 6)
        val kiyoriAccount = resolve(R.string.kiyori_account_title)
        val access = resolve(R.string.kiyori_account_access_group)
        val security = resolve(R.string.kiyori_account_security_group)
        assertEquals(
            "$root › $accountRoot › $kiyoriAccount",
            catalog.single { it.id == "account.kiyori.access" }.path,
        )
        assertEquals(
            "$root › $accountRoot › $kiyoriAccount › $access",
            catalog.single { it.id == "account.kiyori.devices" }.path,
        )
        assertEquals(
            "$root › $accountRoot › $kiyoriAccount › $security",
            catalog.single { it.id == "account.kiyori.password" }.path,
        )

        val localizedPaths =
            (catalog.filter { entry ->
                entry.id.startsWith("appearance.") ||
                    entry.id.startsWith("data.") ||
                    entry.id.startsWith("display.") ||
                    entry.id.startsWith("account.")
            }).map { entry -> entry.path }
        assertTrue(
            "appearance/data/account paths must not embed Chinese literals",
            localizedPaths.none { path -> Regex("[\\u4e00-\\u9fff]").containsMatchIn(path) },
        )
    }

    @Test
    fun `agent settings copy is complete in all seven locales`() {
        val parsed = locales.associateWith { locale -> readStrings(locale, "strings_agent_settings.xml") }
        val base = parsed.getValue("values")
        val placeholders = Regex("%\\d+\\$[sd]")
        fun arguments(text: String) = placeholders.findAll(text).map { it.value }.sorted().toList()
        assertTrue("base strings_agent_settings.xml must not be empty", base.size >= 70)
        for ((locale, strings) in parsed) {
            for ((key, baseValue) in base) {
                val value = strings[key]
                assertTrue("$locale missing agent string $key", !value.isNullOrBlank())
                assertEquals(
                    "$locale changed format arguments for $key",
                    arguments(baseValue),
                    arguments(value.orEmpty()),
                )
            }
        }
        assertTrue(
            "non-Chinese locales must translate agent_settings_title",
            locales.filterNot { it == "values" }.all { locale ->
                parsed.getValue(locale)["agent_settings_title"] != "智能体"
            },
        )
    }

    private fun readStrings(locale: String, fileName: String = "strings.xml"): Map<String, String> {
        val file = repositoryFile("apps/android/src/main/res/$locale/$fileName")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val strings = LinkedHashMap<String, String>()
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            val name = node.attributes?.getNamedItem("name")?.nodeValue
                ?: error("$locale contains an unnamed string")
            val previous = strings.put(name, node.textContent.orEmpty())
            assertTrue("$locale contains duplicate string $name", previous == null)
        }
        return strings
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(6) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }

    private companion object {
        const val SETTINGS_PAGES_SOURCE =
            "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriApplicationSettingsPages.kt"
        const val ACCOUNT_CENTER_UI_SOURCE =
            "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAccountCenterUi.kt"
        const val ACCOUNT_CENTER_PAGES_SOURCE =
            "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAccountCenterPages.kt"
        const val CONNECTED_ACCOUNT_SCREENS_SOURCE =
            "apps/android/src/main/java/com/kiyori/app/ai/shell/ConnectedAccountScreens.kt"
    }
}
