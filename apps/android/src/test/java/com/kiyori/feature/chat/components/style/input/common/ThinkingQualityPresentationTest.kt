package com.kiyori.feature.chat.components.style.input.common

import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.ui.chat.resolveUiModelCapabilityProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThinkingQualityPresentationTest {
    @Test
    fun sharedModelProfileDistinguishesBlankModelsFromModelsWithoutThinkingTiers() {
        fun profile(model: String) = resolveUiModelCapabilityProfile(
            providerType = ApiProviderType.OPENAI_GENERIC,
            apiProtocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            modelName = model,
            apiEndpoint = "https://relay.example/v1/chat/completions",
        )

        assertNull(profile("  "))
        assertEquals(0, resolveThinkingTierOptions(requireNotNull(profile("gpt-4o"))).size)
    }

    @Test
    fun fiveQualityLevelsUseTheSharedSemanticLabels() {
        assertEquals(
            listOf(
                R.string.thinking_quality_low,
                R.string.thinking_quality_medium,
                R.string.thinking_quality_high,
                R.string.thinking_quality_xhigh,
                R.string.thinking_quality_max,
            ),
            (1..5).map(::thinkingQualityLabelRes),
        )
    }

    @Test
    fun outOfRangeLevelsAreClampedToTheVisibleFiveLevelContract() {
        assertEquals(R.string.thinking_quality_low, thinkingQualityLabelRes(Int.MIN_VALUE))
        assertEquals(R.string.thinking_quality_max, thinkingQualityLabelRes(Int.MAX_VALUE))
    }
}
