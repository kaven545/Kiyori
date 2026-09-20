package com.ai.assistance.operit.ui.features.websession.browser

import com.ai.assistance.operit.ui.common.icons.KiyoriActionIcons
import com.ai.assistance.operit.ui.main.shell.kiyoriMinusOneDataItems
import com.ai.assistance.operit.ui.main.shell.kiyoriSettingsHomeGroups
import com.kiyori.design.theme.kiyoriIconRole
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WebSessionEntryIdentityTest {
    private fun sources() = listOf(File("src/main/java"), File("app/src/main/java"))
        .first { it.isDirectory }.resolve("com/ai/assistance/operit/ui")

    @Test
    fun `file and toolbox menus declare distinct functional roles instead of browser slot colors`() {
        mapOf(
            "features/toolbox/screens/filemanager/components/FileContextMenu.kt" to 15,
            "features/toolbox/screens/filemanager/components/FileManagerToolboxDrawer.kt" to 7,
            "features/websession/browser/BrowserToolboxDrawer.kt" to 9,
        ).forEach { (file, expected) ->
            val roles = Regex("KiyoriIconRole\\.(\\w+)").findAll(sources().resolve(file).readText())
                .map { it.groupValues[1] }.toList()
            assertEquals(file, expected, roles.size)
            assertEquals(file, expected, roles.toSet().size)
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
        assertEquals(KiyoriActionIcons.aiAssistant,
            kiyoriSettingsHomeGroups.flatten().single { it.title == "AI 助手" }.icon)
    }

    @Test
    fun `destination headers and nested dialogs reuse the entry glyphs`() {
        val directory = sources().resolve("features/websession/browser")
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
