package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId

enum class AccessProfile(val wireValue: String) {
    STANDARD("standard"),
    CHATGPT_PLAN("chatgpt_plan"),
}

/**
 * In-memory, keyless inference profile bound to a verified ChatGPT Plan registration.
 * Never persisted to [ModelConfigData] DataStore and never synthesizes fake API keys.
 */
data class AccountInferenceProfile(
    val bindingId: BindingId,
    val connectionId: ConnectionId,
    val grantEpoch: Long,
    val modelSlug: String,
    val displayName: String,
    val effortId: String? = null,
    val supportsVision: Boolean = false,
    val supportsTools: Boolean = false,
    val supportsWebSearch: Boolean = false,
) {
    val officialEndpoint: String = OFFICIAL_RESPONSES_ENDPOINT

    /**
     * Builds a transient, keyless compatibility view for prompt/context builders without
     * registering a fake config ID or polluting persistent model config storage.
     */
    fun toTransientModelView(): ModelConfigData =
        ModelConfigData(
            id = "transient:chatgpt_plan:${bindingId.value}",
            name = displayName,
            apiProviderType = ApiProviderType.OPENAI_RESPONSES,
            apiEndpoint = officialEndpoint,
            apiKey = "",
            modelName = modelSlug,
            apiProtocol = ApiProtocol.OPENAI_RESPONSES,
            enableToolCall = supportsTools,
            enableDirectImageProcessing = supportsVision,
            enableDirectAudioProcessing = false,
            enableDirectVideoProcessing = false,
            customHeaders = "{}",
            useMultipleApiKeys = false,
        )

    companion object {
        const val OFFICIAL_RESPONSES_ENDPOINT = "https://api.openai.com/v1/responses"
        const val TRANSPORT_KIND_CHATGPT_PLAN = "RESPONSES_CHATGPT_PLAN"
    }
}
