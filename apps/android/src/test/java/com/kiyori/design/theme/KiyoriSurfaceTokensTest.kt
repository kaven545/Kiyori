package com.kiyori.design.theme

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSurfaceTokensTest {
    // Nearest byte plus one Float ULP for the subtraction in assertEquals.
    private val alphaRoundingTolerance = 0.5f / 255f + Math.ulp(1f)

    @Test
    fun `content canvas and chrome stay calm while grouped pages retain hierarchy`() {
        val light = resolveKiyoriSurfaceColors(KiyoriLightColorScheme)
        val dark = resolveKiyoriSurfaceColors(KiyoriDarkColorScheme)
        assertEquals(androidx.compose.ui.graphics.Color.White, KiyoriLightColorScheme.background)
        assertEquals(KiyoriLightColorScheme.surface, KiyoriLightColorScheme.background)
        assertEquals(KiyoriLightColorScheme.surfaceContainer, light.groupedPage)
        assertTrue(light.card.luminance() > light.groupedPage.luminance())
        assertEquals(KiyoriDarkColorScheme.background, dark.groupedPage)
        assertTrue(dark.card.luminance() > dark.groupedPage.luminance())
    }

    @Test
    fun `reading surfaces stay opaque and readable in app and browser themes`() {
        listOf(KiyoriLightColorScheme, KiyoriDarkColorScheme, KiyoriBrowserLightColorScheme, KiyoriBrowserDarkColorScheme).forEach { scheme ->
            val surfaces = resolveKiyoriSurfaceColors(scheme)
            listOf(surfaces.groupedPage, surfaces.card, surfaces.popup, surfaces.sheet).forEach { surface ->
                assertEquals(1f, surface.alpha, 0f)
                val foreground = scheme.onSurface.luminance()
                val background = surface.luminance()
                assertTrue((maxOf(foreground, background) + 0.05f) / (minOf(foreground, background) + 0.05f) >= 4.5f)
            }
        }
    }

    @Test
    fun `modal scrim stays neutral across themes and preserves underlying context`() {
        listOf(KiyoriLightColorScheme, KiyoriDarkColorScheme).forEach { scheme ->
            val scrim = resolveKiyoriSurfaceColors(scheme).modalScrim
            val expectedAlpha = if (scheme == KiyoriDarkColorScheme) 0.48f else 0.32f
            assertEquals(expectedAlpha, scrim.alpha, alphaRoundingTolerance)
            assertEquals(scrim.red, scrim.green, 0f)
            assertEquals(scrim.green, scrim.blue, 0f)
        }
    }

    @Test
    fun `surface tiers restrict blur to floating chrome and sheets while keeping cards crisp`() {
        listOf(KiyoriLightColorScheme, KiyoriDarkColorScheme).forEach { scheme ->
            val chrome = resolveKiyoriSurfaceTier(scheme, KiyoriSurfaceTier.CHROME)
            val sheet = resolveKiyoriSurfaceTier(scheme, KiyoriSurfaceTier.SHEET)
            val card = resolveKiyoriSurfaceTier(scheme, KiyoriSurfaceTier.CARD)
            val pill = resolveKiyoriSurfaceTier(scheme, KiyoriSurfaceTier.PILL)

            assertTrue(chrome.allowsBlur)
            assertTrue(sheet.allowsBlur)
            val dark = resolveKiyoriIsDarkSurface(scheme)
            // sRGB Color stores alpha on a byte grid. Allow only the rounding to the nearest byte.
            val tolerance = alphaRoundingTolerance
            assertEquals(if (dark) 0.97f else 0.96f, chrome.fallbackFill.alpha, tolerance)
            assertEquals(if (dark) 0.72f else 0.70f, chrome.fill.alpha, tolerance)
            assertEquals(if (dark) 0.86f else 0.82f, sheet.fill.alpha, tolerance)
            assertEquals(1f, sheet.fallbackFill.alpha, 0f)

            assertEquals(false, card.allowsBlur)
            assertEquals(false, pill.allowsBlur)
            assertEquals(if (dark) 0.05f else 0.62f, card.fill.alpha, tolerance)
            assertEquals(if (dark) 0.06f else 0.55f, pill.fill.alpha, tolerance)
            assertEquals(KiyoriSurfaceTokens.outlineWidth, card.hairlineWidth)
        }
    }

    @Test
    fun `mist glass backdrop provides layered gradients glows and translucent frosted cards`() {
        listOf(false, true).forEach { dark ->
            val mist = resolveKiyoriMistBackdropColors(isDark = dark)
            assertTrue(mist.backdropTop != mist.backdropBottom)
            assertTrue(mist.glowPrimary.alpha in 0.2f..0.5f)
            assertTrue(mist.glowSecondary.alpha in 0.2f..0.45f)
            assertEquals(if (dark) 0.05f else 0.62f, mist.cardFill.alpha, alphaRoundingTolerance)
            assertEquals(if (dark) 0.06f else 0.70f, mist.cardRim.alpha, alphaRoundingTolerance)
            assertEquals(if (dark) 0.07f else 0.06f, mist.cardHairline.alpha, alphaRoundingTolerance)
            assertEquals(if (dark) 0.72f else 0.70f, mist.chromeFill.alpha, alphaRoundingTolerance)
            assertTrue(mist.rowDivider.alpha in 0.05f..0.12f)
            assertTrue(mist.sunkenFill.alpha in 0.04f..0.12f)
        }
    }

    @Test
    fun customCanvasDoesNotReverseControlPolarity() {
        for ((base, other) in listOf(KiyoriLightColorScheme to KiyoriDarkColorScheme, KiyoriDarkColorScheme to KiyoriLightColorScheme)) {
            val changed = base.copy(background = other.background)
            assertEquals(resolveKiyoriIsDarkSurface(base), resolveKiyoriIsDarkSurface(changed))
            for (tier in KiyoriSurfaceTier.entries) {
                assertEquals(resolveKiyoriSurfaceTier(base, tier), resolveKiyoriSurfaceTier(changed, tier))
            }
            assertEquals(resolveKiyoriSurfaceColors(base).modalScrim, resolveKiyoriSurfaceColors(changed).modalScrim)
        }
    }
}
