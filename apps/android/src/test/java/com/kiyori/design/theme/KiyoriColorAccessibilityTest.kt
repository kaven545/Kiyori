package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kiyori.feature.toolbox.screens.logcat.LogLevel
import com.kiyori.feature.toolbox.screens.logcat.resolveLogLevelColors
import com.kiyori.feature.toolbox.screens.logcat.resolveLogTagColors
import com.kiyori.integration.ai.onboarding.resolveKiyoriOnboardingColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriColorAccessibilityTest {
    private fun assertReadable(foreground: Color, background: Color) {
        val a = foreground.luminance().toDouble()
        val b = background.luminance().toDouble()
        val ratio = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
        assertTrue("Text contrast $ratio: $foreground on $background", ratio >= 4.5)
    }

    @Test fun `actions are readable as both text links and filled buttons`() {
        for (dark in listOf(false, true)) {
            val scheme = resolveKiyoriColorScheme(dark)
            val settings = resolveKiyoriSettingsColors(dark)
            for (surface in listOf(scheme.surface, scheme.background, settings.pageBackground, settings.cardBackground)) {
                assertReadable(scheme.primary, surface)
                assertReadable(settings.accent, surface)
            }
            assertReadable(scheme.onPrimary, scheme.primary)
            assertReadable(settings.accentContent, settings.accent)
        }
    }

    @Test fun `field outlines and unchecked switch thumbs remain distinguishable on reference surfaces`() {
        for (dark in listOf(false, true)) {
            val scheme = resolveKiyoriColorScheme(dark)
            val settings = resolveKiyoriSettingsColors(dark)
            for (surface in listOf(scheme.background, settings.cardBackground)) {
                val ratio = (maxOf(scheme.outline.luminance(), surface.luminance()) + 0.05f) /
                    (minOf(scheme.outline.luminance(), surface.luminance()) + 0.05f)
                assertTrue("field boundary contrast $ratio", ratio >= 3f)
            }
            val thumb = settings.cardBackground.luminance()
            val track = settings.disabledTrack.luminance()
            assertTrue("unchecked switch contrast", (maxOf(thumb, track) + 0.05f) / (minOf(thumb, track) + 0.05f) >= 3f)
        }
    }

    @Test fun sharedFeedbackUsesTheReadableSemanticPairsOnBothThemes() {
        for (dark in listOf(false, true)) {
            val scheme = resolveKiyoriColorScheme(dark)
            val tokens = resolveKiyoriUiTokens(scheme).colors
            val success = resolveKiyoriSemanticColors(KiyoriSemanticTone.GREEN, dark)
            val warning = resolveKiyoriSemanticColors(KiyoriSemanticTone.ORANGE, dark)
            assertEquals(success.container, tokens.successContainer)
            assertEquals(warning.container, tokens.warningContainer)
            assertReadable(tokens.success, tokens.successContainer)
            assertReadable(tokens.warning, tokens.warningContainer)
            assertReadable(scheme.onPrimaryContainer, tokens.accentContainer)
            assertReadable(scheme.onErrorContainer, tokens.errorContainer)
        }
    }

    @Test fun `semantic status text remains readable in light and dark containers`() {
        for (dark in listOf(false, true)) {
            for (tone in KiyoriSemanticTone.entries) {
                val colors = resolveKiyoriSemanticColors(tone, dark)
                assertReadable(colors.icon, colors.container)
                assertReadable(colors.icon, resolveKiyoriSettingsColors(dark).cardBackground)
            }
            for (level in LogLevel.entries) {
                val colors = resolveLogLevelColors(level, dark)
                assertReadable(colors.icon, colors.container)
            }
        }
    }

    @Test fun `tag colors handle negative hashes deterministically without unreadable HSL hues`() {
        val edge = "polygenelubricants"
        assertEquals(Int.MIN_VALUE, edge.hashCode())
        for (dark in listOf(false, true)) {
            for (tag in listOf(edge, "", "Network", "AndroidRuntime", "中文标签")) {
                val colors = resolveLogTagColors(tag, dark)
                assertEquals(colors, resolveLogTagColors(tag, dark))
                assertReadable(colors.icon, colors.container)
            }
        }
    }

    @Test fun `onboarding palette follows requested host theme and shared action pair`() {
        for (dark in listOf(false, true)) {
            val onboarding = resolveKiyoriOnboardingColors(dark)
            val scheme = resolveKiyoriColorScheme(dark)
            assertEquals(scheme.primary, onboarding.primary)
            assertEquals(scheme.onPrimary, onboarding.onPrimary)
            assertEquals(resolveKiyoriSettingsColors(dark).pageBackground, onboarding.background)
            assertReadable(onboarding.onSurface, onboarding.surface)
            assertReadable(onboarding.onSurfaceVariant, onboarding.surface)
            assertReadable(onboarding.onPrimary, onboarding.primary)
            assertReadable(onboarding.onPrimaryWeak, onboarding.primaryWeak)
        }
    }
}
