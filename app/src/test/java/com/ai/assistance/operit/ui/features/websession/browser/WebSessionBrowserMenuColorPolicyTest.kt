package com.ai.assistance.operit.ui.features.websession.browser

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionBrowserMenuColorPolicyTest {
    @Test
    fun `primary menu retains eighteen identities and AI moves into toolbox`() {
        val tones = WebSessionBrowserMenuTone.entries
        val tonesByRow = tones.groupBy(WebSessionBrowserMenuTone::rowIndex)
        val expectedRows =
            listOf(
                listOf(
                    WebSessionBrowserMenuTone.ADD_BOOKMARK,
                    WebSessionBrowserMenuTone.BOOKMARKS,
                    WebSessionBrowserMenuTone.HISTORY,
                    WebSessionBrowserMenuTone.DOWNLOADS,
                    WebSessionBrowserMenuTone.PLUGINS,
                ),
                listOf(
                    WebSessionBrowserMenuTone.USER_AGENT,
                    WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                    WebSessionBrowserMenuTone.NETWORK_LOG,
                    WebSessionBrowserMenuTone.DIAGNOSTICS,
                    WebSessionBrowserMenuTone.TOOLBOX,
                ),
                listOf(
                    WebSessionBrowserMenuTone.INCOGNITO,
                    WebSessionBrowserMenuTone.READER_MODE,
                    WebSessionBrowserMenuTone.PAGE_SOURCE,
                    WebSessionBrowserMenuTone.AD_MARKING,
                    WebSessionBrowserMenuTone.SITE_CONFIG,
                ),
                listOf(
                    WebSessionBrowserMenuTone.EXIT_BROWSER,
                    WebSessionBrowserMenuTone.COLLAPSE,
                    WebSessionBrowserMenuTone.SETTINGS,
                ),
            )

        assertEquals(19, tones.size)
        assertEquals(listOf(5, 5, 5, 3), (0..3).map { row -> tonesByRow.getValue(row).size })
        assertEquals(
            expectedRows,
            (0..3).map { row ->
                tonesByRow.getValue(row).sortedBy(WebSessionBrowserMenuTone::columnIndex)
            },
        )
        assertEquals(listOf(WebSessionBrowserMenuTone.AI_DIALOGUE), tonesByRow.getValue(-1))
        tonesByRow.forEach { (_, rowTones) ->
            assertEquals(
                rowTones.size,
                rowTones.map(WebSessionBrowserMenuTone::columnIndex).toSet().size,
            )
        }
    }

    @Test
    fun `every menu action has its own color in both themes`() {
        val tones = WebSessionBrowserMenuTone.entries
        val lightColors =
            tones.map { tone -> resolveWebSessionBrowserMenuColors(tone, isDark = false) }
        val darkColors =
            tones.map { tone -> resolveWebSessionBrowserMenuColors(tone, isDark = true) }

        val identities = tones.map { it.role }.toSet().size
        assertEquals(tones.size, identities)
        assertEquals(identities, lightColors.toSet().size)
        assertEquals(identities, darkColors.toSet().size)
        assertEquals(identities, lightColors.map { colors -> colors.icon }.toSet().size)
        assertEquals(identities, darkColors.map { colors -> colors.icon }.toSet().size)
        for (dark in listOf(false, true)) {
            assertFalse(resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.ADD_BOOKMARK, dark) ==
                resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.BOOKMARKS, dark))
            val download = com.kiyori.design.theme.resolveKiyoriIconColors(com.kiyori.design.theme.KiyoriIconRole.DOWNLOAD, dark)
            assertEquals(download.icon, resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.DOWNLOADS, dark).icon)
            assertEquals(download.container, resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.DOWNLOADS, dark).container)
        }
        assertTrue(lightColors.zip(darkColors).all { (light, dark) -> light != dark })
    }

    @Test
    fun `all menu icons retain non text contrast in both themes`() {
        WebSessionBrowserMenuTone.entries.forEach { tone ->
            listOf(false, true).forEach { isDark ->
                val colors = resolveWebSessionBrowserMenuColors(tone, isDark)
                assertTrue(
                    "$tone contrast was ${contrastRatio(colors.icon, colors.container)}",
                    contrastRatio(colors.icon, colors.container) >= 3.0,
                )
            }
        }
    }

    @Test
    fun `plugin identity uses the shared muted plum palette`() {
        assertEquals(
            WebSessionBrowserMenuColors(
                icon = Color(0xFF805D83),
                container = Color(0xFFF4EDF5),
                content = androidx.compose.ui.graphics.lerp(Color(0xFF805D83), Color.Black, 0.24f),
            ),
            resolveWebSessionBrowserMenuColors(
                WebSessionBrowserMenuTone.PLUGINS,
                isDark = false,
            ),
        )
        assertEquals(
            WebSessionBrowserMenuColors(
                icon = Color(0xFFC8A9D3),
                container = Color(0xFF382E3B),
            ),
            resolveWebSessionBrowserMenuColors(
                WebSessionBrowserMenuTone.PLUGINS,
                isDark = true,
            ),
        )
    }

    @Test
    fun `detected media badge reuses the floating sniffer identity`() {
        assertEquals(
            WebSessionBrowserMenuTone.FLOATING_SNIFFER,
            WebSessionDetectedMediaBadgeTone,
        )
        listOf(false, true).forEach { isDark ->
            assertFalse(
                resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.HISTORY, isDark) ==
                    resolveWebSessionBrowserMenuColors(WebSessionBrowserMenuTone.FLOATING_SNIFFER, isDark),
            )
            assertEquals(
                resolveWebSessionBrowserMenuColors(
                    WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                    isDark,
                ),
                resolveWebSessionBrowserMenuColors(WebSessionDetectedMediaBadgeTone, isDark),
            )
        }
    }

    private fun contrastRatio(
        foreground: Color,
        background: Color,
    ): Double {
        val foregroundLuminance = relativeLuminance(foreground)
        val backgroundLuminance = relativeLuminance(background)
        val lighter = maxOf(foregroundLuminance, backgroundLuminance)
        val darker = minOf(foregroundLuminance, backgroundLuminance)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearize(color.red.toDouble()) +
            0.7152 * linearize(color.green.toDouble()) +
            0.0722 * linearize(color.blue.toDouble())

    private fun linearize(channel: Double): Double =
        if (channel <= 0.04045) {
            channel / 12.92
        } else {
            Math.pow((channel + 0.055) / 1.055, 2.4)
        }
}
