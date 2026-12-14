package com.kiyori.feature.chat.components.style.input.common

import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.runtime.api.chat.llmprovider.ModelCapabilityProfile
import com.kiyori.runtime.api.chat.llmprovider.ModelCapabilityResolver
import com.kiyori.runtime.api.chat.llmprovider.ProtocolServiceRoutingPolicy
import com.kiyori.runtime.api.chat.llmprovider.ReasoningEffortValue
import com.kiyori.runtime.api.chat.llmprovider.ReasoningWireFormat

internal data class ThinkingTierOption(
    val effort: ReasoningEffortValue,
    val canonicalLevel: Int,
    @StringRes val labelRes: Int,
)

@StringRes
internal fun thinkingQualityLabelRes(level: Int): Int {
    return when (
        level.coerceIn(
            ApiPreferences.MIN_THINKING_QUALITY_LEVEL,
            ApiPreferences.MAX_THINKING_QUALITY_LEVEL,
        )
    ) {
        1 -> R.string.thinking_quality_low
        2 -> R.string.thinking_quality_medium
        3 -> R.string.thinking_quality_high
        4 -> R.string.thinking_quality_xhigh
        else -> R.string.thinking_quality_max
    }
}

@StringRes
internal fun thinkingEffortLabelRes(effort: ReasoningEffortValue): Int {
    return when (effort) {
        ReasoningEffortValue.NONE,
        ReasoningEffortValue.LOW -> R.string.thinking_quality_low
        ReasoningEffortValue.MEDIUM -> R.string.thinking_quality_medium
        ReasoningEffortValue.HIGH -> R.string.thinking_quality_high
        ReasoningEffortValue.XHIGH -> R.string.thinking_quality_xhigh
        ReasoningEffortValue.MAX -> R.string.thinking_quality_max
    }
}

internal fun resolveUiModelCapabilityProfile(
    providerType: ApiProviderType,
    apiProtocol: ApiProtocol,
    modelName: String,
    apiEndpoint: String,
): ModelCapabilityProfile? {
    if (modelName.isBlank()) return null
    return runCatching {
        val route = ProtocolServiceRoutingPolicy.resolve(providerType, apiProtocol)
        ModelCapabilityResolver.resolve(
            providerType = route.capabilityProviderType,
            modelName = modelName,
            apiEndpoint = apiEndpoint,
            providerIdentityType = route.identityProviderType,
        )
    }.getOrNull()
}

/**
 * 按当前模型真实能力返回要显示的思考强度档位。
 * - DeepSeek: 低 / 高 / 最高（3 档）
 * - GPT-5.6 / GPT-6.x: 低 / 中 / 高 / 极高 / 最高（5 档）
 * - GPT-5.4 / GPT-5.5: 低 / 中 / 高 / 极高（4 档）
 * - GPT-4o / GPT-4.1 等非推理模型: 空列表（隐藏思考强度）
 * - 其它未接入统一 profile 的供应商（如 Claude / Gemini）: 保留 5 档通用调节。
 */
internal fun resolveThinkingTierOptions(profile: ModelCapabilityProfile?): List<ThinkingTierOption> {
    if (profile == null || profile.reasoningWireFormat == ReasoningWireFormat.NONE) {
        return listOf(
            ThinkingTierOption(ReasoningEffortValue.LOW, 1, R.string.thinking_quality_low),
            ThinkingTierOption(ReasoningEffortValue.MEDIUM, 2, R.string.thinking_quality_medium),
            ThinkingTierOption(ReasoningEffortValue.HIGH, 3, R.string.thinking_quality_high),
            ThinkingTierOption(ReasoningEffortValue.XHIGH, 4, R.string.thinking_quality_xhigh),
            ThinkingTierOption(ReasoningEffortValue.MAX, 5, R.string.thinking_quality_max),
        )
    }
    if (!profile.supportsReasoning) {
        return emptyList()
    }
    return profile.distinctSupportedEfforts.map { effort ->
        ThinkingTierOption(
            effort = effort,
            canonicalLevel = profile.canonicalQualityLevelFor(effort),
            labelRes = thinkingEffortLabelRes(effort),
        )
    }
}
