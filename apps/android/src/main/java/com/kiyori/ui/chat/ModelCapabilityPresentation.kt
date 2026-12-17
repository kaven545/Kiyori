package com.kiyori.ui.chat

import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.runtime.api.chat.llmprovider.ModelCapabilityProfile
import com.kiyori.runtime.api.chat.llmprovider.ModelCapabilityResolver
import com.kiyori.runtime.api.chat.llmprovider.ProtocolServiceRoutingPolicy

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
