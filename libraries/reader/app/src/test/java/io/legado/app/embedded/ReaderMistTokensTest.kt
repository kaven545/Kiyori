package io.legado.app.embedded

import android.content.Intent
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderMistTokensTest {

    @After
    fun tearDown() {
        ReaderDesignOwner.resetForTest()
    }

    @Test
    fun `light and dark mist tokens provide distinct non-transparent backdrop and hairline edges`() {
        val light = ReaderMistTokens.light()
        val dark = ReaderMistTokens.dark()

        assertNotEquals(light.backdropTop, dark.backdropTop)
        assertNotEquals(light.backdropBottom, dark.backdropBottom)
        assertEquals(1f, light.backdropTop.alpha, 0.001f)
        assertEquals(1f, dark.backdropTop.alpha, 0.001f)

        assertTrue("Light cardFill should be translucent frosted glass", light.cardFill.alpha in 0.5f..0.75f)
        assertTrue("Dark cardFill should be subtle smoke glass", dark.cardFill.alpha in 0.03f..0.12f)
        assertTrue("Light chromeFill should be semi-opaque", light.chromeFill.alpha in 0.6f..0.85f)
        assertTrue("Dark chromeFill should be semi-opaque", dark.chromeFill.alpha in 0.6f..0.85f)
        assertTrue("Sheet fill should be denser than card fill", light.sheetFill.alpha > light.cardFill.alpha)
        assertTrue("Dark sheet fill should be denser than card fill", dark.sheetFill.alpha > dark.cardFill.alpha)
        assertEquals("Light sheetFallbackFill must be fully opaque L2 mist", 1f, light.sheetFallbackFill.alpha, 0.001f)
        assertEquals("Dark sheetFallbackFill must be fully opaque L2 mist", 1f, dark.sheetFallbackFill.alpha, 0.001f)
        assertTrue(light.cardHairline.alpha > 0f)
        assertTrue(dark.cardHairline.alpha > 0f)
        assertTrue(light.rowDivider.alpha > 0f)
        assertTrue(dark.rowDivider.alpha > 0f)
    }

    @Test
    fun `ReaderDesign resolves default mist tokens when host override is omitted`() {
        val design = ReaderDesign(
            colorScheme = { dark -> if (dark) darkColorScheme() else lightColorScheme() },
            typography = Typography(),
            shapes = Shapes(),
        )

        assertEquals(ReaderMistTokens.light(), design.resolveMistTokens(darkTheme = false))
        assertEquals(ReaderMistTokens.dark(), design.resolveMistTokens(darkTheme = true))
    }

    @Test
    fun `ReaderDesign honors custom host mist token factory`() {
        val customLight = ReaderMistTokens.light().copy(backdropTop = Color(0xFF112233))
        val customDark = ReaderMistTokens.dark().copy(backdropTop = Color(0xFF332211))
        val design = ReaderDesign(
            colorScheme = { dark -> if (dark) darkColorScheme() else lightColorScheme() },
            typography = Typography(),
            shapes = Shapes(),
            mistTokens = { dark -> if (dark) customDark else customLight },
        )

        assertEquals(customLight, design.resolveMistTokens(darkTheme = false))
        assertEquals(customDark, design.resolveMistTokens(darkTheme = true))
    }

    @Test
    fun `ReaderHostAppearance resolves system and explicit dark theme correctly`() {
        val systemAppearance = ReaderHostAppearance(useSystemTheme = true, darkTheme = false)
        assertTrue(systemAppearance.resolveDarkTheme(systemDark = true))
        assertFalse(systemAppearance.resolveDarkTheme(systemDark = false))

        val forcedDark = ReaderHostAppearance(useSystemTheme = false, darkTheme = true)
        assertTrue(forcedDark.resolveDarkTheme(systemDark = false))

        val forcedLight = ReaderHostAppearance(useSystemTheme = false, darkTheme = false)
        assertFalse(forcedLight.resolveDarkTheme(systemDark = true))
    }

    @Test
    fun `ReaderDesignOwner install is idempotent-guarded and reset clears state`() {
        assertNull(ReaderDesignOwner.design)
        val design = ReaderDesign(
            colorScheme = { dark -> if (dark) darkColorScheme() else lightColorScheme() },
            typography = Typography(),
            shapes = Shapes(),
        )
        ReaderDesignOwner.install(design)
        assertNotNull(ReaderDesignOwner.design)
        assertEquals(design, ReaderDesignOwner.design)

        var threw = false
        try {
            ReaderDesignOwner.install(design)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Second install should throw IllegalStateException", threw)

        ReaderDesignOwner.resetForTest()
        assertNull(ReaderDesignOwner.design)
        assertNull(ReaderDesignOwner.appearance)
    }

    @Test
    fun `ReaderDesignOwner accept ignores null intent`() {
        ReaderDesignOwner.accept(null as Intent?)
        assertNull(ReaderDesignOwner.appearance)
    }
}
