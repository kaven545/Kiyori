package com.kiyori.feature.player

import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.kiyori.runtime.player.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerVisualPresetsTest {
    @Test
    fun `all presets expose clean names distinct configs and round-trip matching`() {
        val presets = PlayerVisualPreset.entries
        assertTrue(presets.size >= 8)
        assertEquals(presets.size, presets.map { it.title }.toSet().size)
        assertEquals(presets.size, presets.map { it.shortTitle }.toSet().size)
        presets.forEach { preset ->
            assertFalse(preset.title, preset.title.contains("满血"))
            assertFalse(preset.title, preset.title.contains("防撕裂"))
            assertTrue(preset.specTag.isNotBlank())
            assertTrue(preset.description.isNotBlank())

            val vfi = preset.buildFrameInterpolation(PlayerFrameInterpolationSettings(), recommendedFpsCap = 120)
            val simulated =
                PlayerSettings(
                    decoderBackend = preset.preferredDecoder ?: PlayerSettings().decoderBackend,
                    rememberAnime4KMode = preset.rememberAnime4K,
                    anime4KMode = preset.anime4KMode,
                    rememberFrameInterpolation = preset.rememberVfi,
                    frameInterpolation = vfi,
                    videoColor = preset.colorPreset.settings,
                )
            assertEquals(preset, PlayerVisualPreset.findMatchingSettings(simulated))
            assertEquals(
                preset,
                PlayerVisualPreset.findMatchingLiveState(
                    anime4KMode = preset.anime4KMode,
                    frameInterpolation = vfi,
                    videoColor = preset.colorPreset.settings,
                ),
            )
        }
    }

    @Test
    fun `preset categories partition anime cinema and general presets cleanly`() {
        assertTrue(PlayerVisualPreset.forCategory(PlayerVisualPresetCategory.ANIME).size >= 3)
        assertTrue(PlayerVisualPreset.forCategory(PlayerVisualPresetCategory.CINEMA).size >= 3)
        assertTrue(PlayerVisualPreset.forCategory(PlayerVisualPresetCategory.GENERAL).size >= 2)
        assertEquals(
            PlayerVisualPreset.entries,
            PlayerVisualPreset.forCategory(PlayerVisualPresetCategory.ALL),
        )
        assertNotNull(PlayerVisualPreset.findMatchingSettings(PlayerSettings()))
    }
}
