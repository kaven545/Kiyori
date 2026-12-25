package com.kiyori.feature.toolbox

import androidx.compose.ui.graphics.Color
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.feature.player.PlayerBottomControlLayoutMode
import com.kiyori.feature.player.detectSeekScrubMilestoneCrossed
import com.kiyori.feature.player.resolvePlayerAbLoopTopPaddingDp
import com.kiyori.feature.player.resolvePlayerBottomControlPolicy
import com.kiyori.runtime.player.PlayerChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch H 工具箱与媒体深层子页重构单元测试：
 * 覆盖工具箱图标样式与紧凑密度、视频播放器竖/横屏 A-B 循环避让、窄竖屏播控折叠策略及进度里程碑触觉检测。
 */
class ToolboxAndMediaSubpagesRefactorTest {

    @Test
    fun `portrait vs landscape ab loop top offset avoids two-row portrait top controls`() {
        val portraitOffset = resolvePlayerAbLoopTopPaddingDp(isPortrait = true)
        val landscapeOffset = resolvePlayerAbLoopTopPaddingDp(isPortrait = false)

        assertEquals(108f, portraitOffset, 0.01f)
        assertEquals(60f, landscapeOffset, 0.01f)
        assertTrue("竖屏 A-B 循环徽章应避让双行顶栏", portraitOffset > landscapeOffset)
    }

    @Test
    fun `toolbox icon appearance resolves all four feature icon styles distinctly`() {
        val semanticContainer = Color(0xFFE5ECFF)
        val semanticIcon = Color(0xFF256DB0)
        val monochromeContainer = Color(0xFFE9ECF2)
        val monochromeIcon = Color(0xFF1E232E)

        val soft = resolveToolboxIconAppearance(
            style = KiyoriFeatureIconStyle.SOFT_TINTED,
            semanticContainer = semanticContainer,
            semanticIcon = semanticIcon,
            monochromeContainer = monochromeContainer,
            monochromeIcon = monochromeIcon,
        )
        assertEquals(semanticContainer, soft.containerColor)
        assertEquals(semanticIcon, soft.iconColor)
        assertNull(soft.borderColor)
        assertEquals(0f, soft.borderWidthDp, 0.01f)

        val mono = resolveToolboxIconAppearance(
            style = KiyoriFeatureIconStyle.MONOCHROME,
            semanticContainer = semanticContainer,
            semanticIcon = semanticIcon,
            monochromeContainer = monochromeContainer,
            monochromeIcon = monochromeIcon,
        )
        assertEquals(monochromeContainer, mono.containerColor)
        assertEquals(monochromeIcon, mono.iconColor)
        assertNotNull(mono.borderColor)
        assertTrue(mono.borderWidthDp > 0f)

        val outlined = resolveToolboxIconAppearance(
            style = KiyoriFeatureIconStyle.OUTLINED,
            semanticContainer = semanticContainer,
            semanticIcon = semanticIcon,
            monochromeContainer = monochromeContainer,
            monochromeIcon = monochromeIcon,
        )
        assertEquals(Color.Transparent, outlined.containerColor)
        assertEquals(semanticIcon, outlined.iconColor)
        assertNotNull(outlined.borderColor)
        assertEquals(1f, outlined.borderWidthDp, 0.01f)

        val vibrantDarkSeed = resolveToolboxIconAppearance(
            style = KiyoriFeatureIconStyle.VIBRANT_SOLID,
            semanticContainer = semanticContainer,
            semanticIcon = semanticIcon,
            monochromeContainer = monochromeContainer,
            monochromeIcon = monochromeIcon,
        )
        assertEquals(semanticIcon, vibrantDarkSeed.containerColor)
        assertEquals(Color.White, vibrantDarkSeed.iconColor)
        assertNull(vibrantDarkSeed.borderColor)

        val vibrantBrightSeed = resolveToolboxIconAppearance(
            style = KiyoriFeatureIconStyle.VIBRANT_SOLID,
            semanticContainer = semanticContainer,
            semanticIcon = Color(0xFFA8D4FF),
            monochromeContainer = monochromeContainer,
            monochromeIcon = monochromeIcon,
        )
        assertEquals(Color(0xFFA8D4FF), vibrantBrightSeed.containerColor)
        assertEquals(Color(0xFF14171F), vibrantBrightSeed.iconColor)
    }

    @Test
    fun `player bottom control policy adapts across landscape wide portrait and narrow portrait widths`() {
        val landscape = resolvePlayerBottomControlPolicy(isPortrait = false, availableWidthDp = 640f)
        assertEquals(PlayerBottomControlLayoutMode.FULL_NINE_SINGLE_ROW, landscape.mode)
        assertTrue(landscape.showInlineQueueSkip)
        assertTrue(landscape.showInlineSeekStep)
        assertFalse(landscape.showOverflowMoreButton)

        val tabletPortrait = resolvePlayerBottomControlPolicy(isPortrait = true, availableWidthDp = 500f)
        assertEquals(PlayerBottomControlLayoutMode.FULL_NINE_SINGLE_ROW, tabletPortrait.mode)
        assertTrue(tabletPortrait.showInlineQueueSkip)

        val phonePortrait360 = resolvePlayerBottomControlPolicy(isPortrait = true, availableWidthDp = 336f)
        assertEquals(PlayerBottomControlLayoutMode.NARROW_PORTRAIT_SEVEN, phonePortrait360.mode)
        assertFalse(phonePortrait360.showInlineQueueSkip)
        assertTrue(phonePortrait360.showInlineSeekStep)

        val narrowPortrait320 = resolvePlayerBottomControlPolicy(isPortrait = true, availableWidthDp = 296f)
        assertEquals(PlayerBottomControlLayoutMode.NARROW_PORTRAIT_SIX, narrowPortrait320.mode)
        assertFalse(narrowPortrait320.showInlineQueueSkip)
        assertFalse(narrowPortrait320.showInlineSeekStep)
        assertTrue(narrowPortrait320.showOverflowMoreButton)
    }

    @Test
    fun `toolbox compact density tightens spacing while strictly preserving 48dp touch height`() {
        val comfortable = resolveToolboxDensitySpec(compactDensity = false)
        val compact = resolveToolboxDensitySpec(compactDensity = true)

        assertTrue(compact.gridItemVerticalPaddingDp < comfortable.gridItemVerticalPaddingDp)
        assertTrue(compact.gridItemSpacingDp < comfortable.gridItemSpacingDp)
        assertTrue(compact.listRowMinHeightDp < comfortable.listRowMinHeightDp)
        assertTrue(compact.listRowVerticalPaddingDp < comfortable.listRowVerticalPaddingDp)
        assertTrue(compact.capsuleHorizontalPaddingDp < comfortable.capsuleHorizontalPaddingDp)
        assertTrue(compact.capsuleVerticalPaddingDp < comfortable.capsuleVerticalPaddingDp)
        assertTrue("紧凑模式下列表项触控高度必须保持 >= 48dp", compact.listRowMinHeightDp >= 48f)
        assertTrue("标准模式下列表项触控高度必须保持 >= 48dp", comfortable.listRowMinHeightDp >= 48f)
    }

    @Test
    fun `seek scrub milestone detection triggers on chapter and ab loop boundaries`() {
        val chapters = listOf(
            PlayerChapter(title = "OP", startSeconds = 30.0),
            PlayerChapter(title = "Main", startSeconds = 120.0),
        )
        val abRange = 0.25f..0.75f // 50s .. 150s for 200s video

        assertTrue(detectSeekScrubMilestoneCrossed(28.0, 31.0, 200.0, chapters, null))
        assertTrue(detectSeekScrubMilestoneCrossed(31.0, 29.0, 200.0, chapters, null))
        assertFalse(detectSeekScrubMilestoneCrossed(35.0, 45.0, 200.0, chapters, null))

        assertTrue(detectSeekScrubMilestoneCrossed(48.0, 52.0, 200.0, emptyList(), abRange))
        assertTrue(detectSeekScrubMilestoneCrossed(152.0, 148.0, 200.0, emptyList(), abRange))
        assertFalse(detectSeekScrubMilestoneCrossed(60.0, 60.0, 200.0, chapters, abRange))
        assertFalse(detectSeekScrubMilestoneCrossed(28.0, 31.0, 0.0, chapters, abRange))
    }
}
