package com.kiyori.feature.chat.screens

import com.kiyori.feature.chat.components.ChatStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGlassSamplingPlanTest {
    private fun plan(
        chatStyle: ChatStyle = ChatStyle.CURSOR,
        chatInputTransparent: Boolean = false,
        chatInputLiquidGlass: Boolean = false,
        chatInputWaterGlass: Boolean = false,
        cursorUserBubbleLiquidGlass: Boolean = false,
        cursorUserBubbleWaterGlass: Boolean = false,
        bubbleUserBubbleLiquidGlass: Boolean = false,
        bubbleUserBubbleWaterGlass: Boolean = false,
        bubbleAiBubbleLiquidGlass: Boolean = false,
        bubbleAiBubbleWaterGlass: Boolean = false,
        liquidGlassSupported: Boolean = true,
        waterGlassSupported: Boolean = true,
        isOccludedByFullscreenOverlay: Boolean = false,
    ): ChatGlassSamplingPlan =
        resolveChatGlassSamplingPlan(
            chatStyle = chatStyle,
            chatInputTransparent = chatInputTransparent,
            chatInputLiquidGlass = chatInputLiquidGlass,
            chatInputWaterGlass = chatInputWaterGlass,
            cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
            cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
            bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
            bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
            bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
            bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
            liquidGlassSupported = liquidGlassSupported,
            waterGlassSupported = waterGlassSupported,
            isOccludedByFullscreenOverlay = isOccludedByFullscreenOverlay,
        )

    @Test
    fun allGlassDisabledCapturesNothing() {
        val result = plan()

        assertFalse(result.captureBackgroundForLiquidGlass)
        assertFalse(result.captureChatContentForLiquidGlass)
        assertFalse(result.captureBackgroundForBubbleWaterGlass)
        assertFalse(result.captureForInputWaterGlass)
        assertFalse(result.needsBackgroundSamplingLayer)
    }

    @Test
    fun transparentInputLiquidGlassCapturesBackgroundAndChatContentSiblingsOnly() {
        val result =
            plan(
                chatInputTransparent = true,
                chatInputLiquidGlass = true,
            )

        assertTrue(result.captureBackgroundForLiquidGlass)
        assertTrue(result.captureChatContentForLiquidGlass)
        assertFalse(result.captureBackgroundForBubbleWaterGlass)
        assertFalse(result.captureForInputWaterGlass)
        assertTrue(result.needsBackgroundSamplingLayer)
    }

    @Test
    fun opaqueInputSuppressesInputGlassSamplingEvenWhenPersistedFlagsAreTrue() {
        val result =
            plan(
                chatInputTransparent = false,
                chatInputLiquidGlass = true,
                chatInputWaterGlass = true,
            )

        assertFalse(result.captureBackgroundForLiquidGlass)
        assertFalse(result.captureChatContentForLiquidGlass)
        assertFalse(result.captureBackgroundForBubbleWaterGlass)
        assertFalse(result.captureForInputWaterGlass)
        assertFalse(result.needsBackgroundSamplingLayer)
    }

    @Test
    fun waterGlassTakesPrecedenceWhenBothInputFlagsArePersistedTrue() {
        val result =
            plan(
                chatInputTransparent = true,
                chatInputLiquidGlass = true,
                chatInputWaterGlass = true,
            )

        assertFalse(result.captureBackgroundForLiquidGlass)
        assertFalse(result.captureChatContentForLiquidGlass)
        assertFalse(result.captureBackgroundForBubbleWaterGlass)
        assertTrue(result.captureForInputWaterGlass)
        assertTrue(result.needsBackgroundSamplingLayer)
    }

    @Test
    fun cursorBubbleGlassOnlyCapturesBackgroundAndIgnoresBubbleStyleFlags() {
        val liquidOnly =
            plan(
                chatStyle = ChatStyle.CURSOR,
                cursorUserBubbleLiquidGlass = true,
                bubbleUserBubbleWaterGlass = true,
                bubbleAiBubbleWaterGlass = true,
            )
        assertEquals(
            ChatGlassSamplingPlan(
                captureBackgroundForLiquidGlass = true,
                captureChatContentForLiquidGlass = false,
                captureBackgroundForBubbleWaterGlass = false,
                captureForInputWaterGlass = false,
            ),
            liquidOnly,
        )

        val waterWinsOverLiquid =
            plan(
                chatStyle = ChatStyle.CURSOR,
                cursorUserBubbleLiquidGlass = true,
                cursorUserBubbleWaterGlass = true,
            )
        assertEquals(
            ChatGlassSamplingPlan(
                captureBackgroundForLiquidGlass = false,
                captureChatContentForLiquidGlass = false,
                captureBackgroundForBubbleWaterGlass = true,
                captureForInputWaterGlass = false,
            ),
            waterWinsOverLiquid,
        )
    }

    @Test
    fun bubbleStyleSupportsMixedUserAndAiGlassModesWithoutCyclicInputCapture() {
        val mixed =
            plan(
                chatStyle = ChatStyle.BUBBLE,
                chatInputTransparent = true,
                chatInputWaterGlass = true,
                cursorUserBubbleLiquidGlass = true,
                bubbleUserBubbleLiquidGlass = true,
                bubbleAiBubbleWaterGlass = true,
            )

        assertEquals(
            ChatGlassSamplingPlan(
                captureBackgroundForLiquidGlass = true,
                captureChatContentForLiquidGlass = false,
                captureBackgroundForBubbleWaterGlass = true,
                captureForInputWaterGlass = true,
            ),
            mixed,
        )
        assertTrue(mixed.needsBackgroundSamplingLayer)
    }

    @Test
    fun unsupportedApiLevelsDisableAllHardwareSampling() {
        val result =
            plan(
                chatStyle = ChatStyle.BUBBLE,
                chatInputTransparent = true,
                chatInputLiquidGlass = true,
                bubbleUserBubbleLiquidGlass = true,
                bubbleAiBubbleWaterGlass = true,
                liquidGlassSupported = false,
                waterGlassSupported = false,
            )

        assertFalse(result.needsBackgroundSamplingLayer)
        assertFalse(result.captureChatContentForLiquidGlass)
    }

    @Test
    fun fullscreenOverlayOcclusionDisablesOffscreenGlassRecording() {
        val result =
            plan(
                chatStyle = ChatStyle.BUBBLE,
                chatInputTransparent = true,
                chatInputLiquidGlass = true,
                bubbleUserBubbleWaterGlass = true,
                isOccludedByFullscreenOverlay = true,
            )

        assertFalse(result.needsBackgroundSamplingLayer)
        assertFalse(result.captureBackgroundForLiquidGlass)
        assertFalse(result.captureChatContentForLiquidGlass)
        assertFalse(result.captureBackgroundForBubbleWaterGlass)
        assertFalse(result.captureForInputWaterGlass)
    }
}
