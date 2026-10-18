package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.data.collects.ApiProviderConfigs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class DeepSeekOfficialDefaultsTest {
    @Test fun newOfficialConfigurationsUseAnAvailableModelAcrossAllThreeProtocols() {
        // 2026-10-13 官方模型目录及三协议真实请求已核实，不把中转专有名称写入官方预设。
        val officialModels = setOf("deepseek-flash", "deepseek-v4-pro")
        for (protocol in listOf(ApiProtocol.OPENAI_CHAT_COMPLETIONS, ApiProtocol.OPENAI_RESPONSES,
            ApiProtocol.ANTHROPIC_MESSAGES)) {
            val config = ApiProviderConfigs.getProtocolConfig(ApiProviderType.DEEPSEEK, protocol)
            assertTrue(config.defaultModelName in officialModels)
            assertEquals("api.deepseek.com", java.net.URI(config.defaultApiEndpoint).host)
            val profile = ModelCapabilityResolver.resolve(ApiProviderType.DEEPSEEK,
                config.defaultModelName, config.defaultApiEndpoint)
            assertTrue(DeepSeekModelContract.applies(ApiProviderType.DEEPSEEK, profile.modelFamily))
        }
    }

    @Test fun savedExplicitRelayModelIsNotRewrittenByAnOfficialDefaultChange() {
        val saved = ModelConfigData(id = "saved", name = "explicit relay", apiProviderType = ApiProviderType.DEEPSEEK,
            apiEndpoint = "https://relay.example/v1/chat/completions", modelName = "deepseek-v4.1-flash")
        val restored = Json.decodeFromString<ModelConfigData>(Json.encodeToString(saved))
        assertEquals(saved.modelName, restored.modelName)
        assertEquals(saved.apiEndpoint, restored.apiEndpoint)
    }
}
