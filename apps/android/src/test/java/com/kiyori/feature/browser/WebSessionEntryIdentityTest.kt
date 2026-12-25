package com.kiyori.feature.browser

import com.ai.assistance.operit.R
import com.kiyori.app.ai.shell.KiyoriSettingsHomeAction
import com.kiyori.app.ai.shell.kiyoriMinusOneDataItems
import com.kiyori.app.ai.shell.kiyoriSettingsHomeGroups
import com.kiyori.design.theme.kiyoriIconRole
import com.kiyori.ui.common.icons.KiyoriActionIcons
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WebSessionEntryIdentityTest {
    private fun sources() = listOf(File("src/main/java"), File("apps/android/src/main/java"))
        .first { it.isDirectory }.resolve("com/kiyori/feature")

    @Test
    fun `file and toolbox menus declare functional roles instead of browser slot colors`() {
        mapOf(
            "files/components/FileContextMenu.kt" to listOf("DOCUMENT", "FOLDER", "DOWNLOAD", "DANGER",
                "SITE_SETTINGS", "BACKUP", "UPLOAD", "LINK", "STORAGE", "TOOLS", "SECURITY", "AUTOMATION", "BROWSER", "FAVORITE", "ACCOUNT"),
            "files/components/FileManagerToolboxDrawer.kt" to listOf("AI", "BROWSER", "DANGER", "SECURITY", "AUTOMATION", "SUCCESS", "NETWORK", "HISTORY"),
            // 同一功能类别共用语义色；按菜单槽位强求全异会破坏阅读/浏览角色的一致性。
            "browser/BrowserToolboxDrawer.kt" to listOf("AI", "FOLDER", "READING", "READING", "READING", "SECURITY",
                "READING", "AUDIO", "BROWSER", "TOOLS", "DOWNLOAD", "DANGER", "ACCOUNT", "LINK", "LINK"),
        ).forEach { (file, expected) ->
            val roles = Regex("KiyoriIconRole\\.(\\w+)").findAll(sources().resolve(file).readText())
                .map { it.groupValues[1] }.toList()
            assertEquals(file, expected, roles)
        }
    }

    @Test
    fun `entry glyph and explicit menu tone resolve the same identity`() {
        listOf(
            KiyoriActionIcons.userAgent to WebSessionBrowserMenuTone.USER_AGENT,
            KiyoriActionIcons.mediaDiscovery to WebSessionBrowserMenuTone.FLOATING_SNIFFER,
            KiyoriActionIcons.networkLog to WebSessionBrowserMenuTone.NETWORK_LOG,
            KiyoriActionIcons.diagnostics to WebSessionBrowserMenuTone.DIAGNOSTICS,
            KiyoriActionIcons.bookmarks to WebSessionBrowserMenuTone.BOOKMARKS,
            KiyoriActionIcons.history to WebSessionBrowserMenuTone.HISTORY,
            KiyoriActionIcons.siteSettings to WebSessionBrowserMenuTone.SITE_CONFIG,
            KiyoriActionIcons.toolbox to WebSessionBrowserMenuTone.TOOLBOX,
        ).forEach { (icon, tone) -> assertEquals(icon.name, tone.role, kiyoriIconRole(icon.name)) }
    }

    @Test
    fun `extension surfaces no longer use the bright purple identity`() {
        listOf(false, true).forEach { isDark ->
            val extension = resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.PLUGINS, isDark)
            val market = com.kiyori.design.theme.resolveKiyoriIconColors(
                com.kiyori.design.theme.KiyoriIconRole.EXTENSION,
                isDark,
            )
            assertEquals(extension.icon, market.icon)
            assertFalse(extension.icon == androidx.compose.ui.graphics.Color(0xFFB34ED5))
            assertFalse(extension.icon == androidx.compose.ui.graphics.Color(0xFFE39AF5))
        }
    }

    @Test
    fun `minus one data colors differ and settings uses the AI sparkle`() {
        for (dark in listOf(false, true)) {
            val colors = kiyoriMinusOneDataItems.map { resolveWebSessionBrowserMenuColors(it.tone, dark) }
            assertEquals(4, colors.map { it.icon }.toSet().size)
            assertEquals(4, colors.map { it.container }.toSet().size)
        }
        val assistant = kiyoriSettingsHomeGroups.flatten().single { it.action == KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT }
        assertEquals(R.string.agent_settings_title, assistant.titleRes)
        assertEquals(KiyoriActionIcons.aiAssistant, assistant.icon)
    }

    @Test
    fun `destination headers and nested dialogs reuse the entry glyphs`() {
        val directory = sources().resolve("browser")
        mapOf(
            "WebSessionBrowserUserAgentDialog.kt" to "userAgent",
            "WebSessionMediaCandidateSheet.kt" to "mediaDiscovery",
            "WebSessionNetworkLogSheet.kt" to "networkLog",
            "WebSessionBrowserDiagnosticSheet.kt" to "diagnostics",
        ).forEach { (file, icon) ->
            val source = directory.resolve(file).readText()
            assertTrue(file, source.contains("= KiyoriActionIcons.$icon,"))
            val expected = if (icon == "userAgent") 3 else if (icon == "mediaDiscovery") 4 else if (icon == "networkLog") 3 else 1
            assertEquals(file, expected, Regex("= KiyoriActionIcons\\.$icon,").findAll(source).count())
        }
        val badge = directory.resolve("WebSessionBrowserMenuColors.kt").readText()
        assertFalse("Explicit destination identity must not be replaced by glyph guessing",
            badge.contains("kiyoriIconColors(imageVector)"))
    }
}
