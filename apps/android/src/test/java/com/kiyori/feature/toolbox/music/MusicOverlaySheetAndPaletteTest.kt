package com.kiyori.feature.toolbox.music

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class MusicOverlaySheetAndPaletteTest {
    @Test fun `overlay sheet controller intercepts inner back then closes smoothly and runs handoff`() {
        val controller = MusicOverlaySheetController()
        val token = Any()
        var inSubPage = true
        var dismissed = false
        var handoffRan = false

        controller.attachOrUpdate(
            token = token,
            partialVisibleFraction = 0.65f,
            gesturesEnabled = true,
            onDismiss = { dismissed = true },
            onBackIntercept = {
                if (inSubPage) {
                    inSubPage = false
                    true
                } else {
                    false
                }
            },
            content = { _, _ -> },
        )

        assertTrue(controller.hasActiveSheet)
        assertTrue(controller.isVisible)
        // First back stays inside sheet to exit subpage
        assertTrue(controller.handleBack())
        assertFalse(inSubPage)
        assertTrue(controller.isVisible)
        assertFalse(dismissed)

        // Second back starts smooth hide animation
        val instanceId = controller.activeEntry!!.instanceId
        controller.requestClose { handoffRan = true }
        assertFalse(controller.isVisible)
        assertFalse(dismissed)
        assertFalse(handoffRan)

        // Completing hide animation invokes onDismiss then queued follow-up
        controller.notifyHidden(instanceId)
        assertFalse(controller.hasActiveSheet)
        assertTrue(dismissed)
        assertTrue(handoffRan)
    }

    @Test fun `cover palette extractor picks distinct dominant hues and falls back on grayscale`() {
        val fallbackP = Color(0xFF112233)
        val fallbackS = Color(0xFF445566)
        val fallbackA = Color(0xFF778899)

        // Empty and neutral grayscale fall back cleanly
        val gray = IntArray(16) { 0xFF808080.toInt() }
        val grayPalette = extractMusicCoverPalette(gray, fallbackP, fallbackS, fallbackA)
        assertEquals(fallbackP, grayPalette.primary)

        // Saturated red + blue pixels extract distinct primary and secondary hues
        val mixed = IntArray(20) { idx ->
            if (idx < 12) 0xFFE53935.toInt() else 0xFF1E88E5.toInt()
        }
        val palette = extractMusicCoverPalette(mixed, fallbackP, fallbackS, fallbackA)
        assertTrue(palette.primary.red > 0.7f && palette.primary.blue < 0.3f)
        assertTrue(palette.secondary.blue > 0.7f && palette.secondary.red < 0.3f)
    }
}
