package com.kiyori.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriDshLayoutKitTest {
    @Test
    fun `hero value splitter separates tabular numeral and trailing unit cleanly`() {
        assertEquals("12" to " 分钟", kiyoriSplitHeroValueUnit("12 分钟"))
        assertEquals("85" to "%", kiyoriSplitHeroValueUnit("85%"))
        assertEquals("1.2" to " GB", kiyoriSplitHeroValueUnit(" 1.2 GB "))
        assertEquals("03:45" to " / 10:00", kiyoriSplitHeroValueUnit("03:45 / 10:00"))

        val bareNumber = kiyoriSplitHeroValueUnit("34")
        assertEquals("34", bareNumber.first)
        assertNull(bareNumber.second)

        val semver = kiyoriSplitHeroValueUnit("0.2.1-rc.2")
        assertEquals("0.2.1-rc.2", semver.first)
        assertNull(semver.second)
    }

    @Test
    fun `identity palette index is deterministic and in range`() {
        val a1 = kiyoriIdentityPaletteIndex("com.kiyori.mcp.github", 8)
        val a2 = kiyoriIdentityPaletteIndex("com.kiyori.mcp.github", 8)
        assertEquals(a1, a2)
        assertTrue(a1 in 0 until 8)
        assertEquals(0, kiyoriIdentityPaletteIndex("anything", 0))
    }

    @Test
    fun `identity initial strips common prefixes and respects explicit title`() {
        assertEquals("G", kiyoriIdentityInitial("mcp-server-github"))
        assertEquals("T", kiyoriIdentityInitial("org/kiyori-plugin-terminal"))
        assertEquals("清", kiyoriIdentityInitial("pkg.alpha", title = "清漪助手"))
        assertEquals("K", kiyoriIdentityInitial("   ", title = "  "))
    }
}
