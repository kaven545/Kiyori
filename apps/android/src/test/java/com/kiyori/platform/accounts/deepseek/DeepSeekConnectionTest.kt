package com.kiyori.platform.accounts.deepseek

import com.ai.assistance.operit.data.model.ApiKeyInfo
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.integration.ai.accounts.DeepSeekApiProjection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekConnectionTest {
    @Test
    fun `keeps DeepSeek Host account and official API keys independent and handles 40003 invalidation`() = runBlocking {
        val bridge = DeepSeekAccountBridge(remoteClient = UnavailableDshHostClient)
        assertEquals(HealthState.HOST_MISSING, bridge.overview.value.health)
        assertEquals(0, bridge.overview.value.apiConfigCount)

        // Adding API config updates API count without faking a signed-in DeepSeek account.
        bridge.updateApiConfigCount(1)
        assertEquals(1, bridge.overview.value.apiConfigCount)
        assertTrue(bridge.overview.value.registrations.isEmpty())

        // Applying a valid Host snapshot shows verified account, and 40003 invalidates only matching epoch.
        bridge.applySnapshot(
            DshAccountHostSnapshot(
                hostId = "local-dsh",
                hostEpoch = 5L,
                credentialStored = true,
                remoteAccepted = true,
                registrationId = "dsh_reg_1",
                maskedProfileLabel = "ds***@example.com",
                phase = DshSignInPhase.SUCCEEDED,
                attemptId = null,
                authorizeUrl = null,
            ),
        )
        assertEquals(IdentityState.VERIFIED, bridge.overview.value.activeRegistration?.identity)

        // Stale epoch 4 must NOT invalidate epoch 5.
        bridge.onHostCredentialRejected(hostEpoch = 4L, errorCode = "40003")
        assertEquals(IdentityState.VERIFIED, bridge.overview.value.activeRegistration?.identity)

        // Matching epoch 5 invalidates cleanly while preserving API config count.
        bridge.onHostCredentialRejected(hostEpoch = 5L, errorCode = "40003")
        assertEquals(IdentityState.REAUTH_REQUIRED, bridge.overview.value.activeRegistration?.identity)
        assertEquals(1, bridge.overview.value.apiConfigCount)
    }

    @Test
    fun `single-key DeepSeek balance lookup rejects relay endpoints and multi-key ambiguity`() = runBlocking {
        val projection = DeepSeekApiProjection(modelConfigManager = null)
        val relayConfig = ModelConfigData(
            id = "relay",
            name = "Relay",
            apiProviderType = ApiProviderType.DEEPSEEK,
            apiEndpoint = "https://relay.example.com/v1/chat/completions",
            apiKey = "sk-relay",
            modelName = "deepseek-chat",
        )
        assertFalse(DeepSeekApiProjection.isOfficialDeepSeekEndpoint(relayConfig.apiEndpoint))
        assertTrue(projection.queryOfficialBalance(relayConfig).isFailure)

        val multiKeyConfig = ModelConfigData(
            id = "official-pool",
            name = "Official Pool",
            apiProviderType = ApiProviderType.DEEPSEEK,
            apiEndpoint = "https://api.deepseek.com/v1/chat/completions",
            apiKey = "",
            modelName = "deepseek-chat",
            useMultipleApiKeys = true,
            apiKeyPool = listOf(
                ApiKeyInfo(id = "k1", key = "sk-one", name = "Key A", isEnabled = true),
                ApiKeyInfo(id = "k2", key = "sk-two", name = "Key B", isEnabled = true),
            ),
            currentKeyIndex = 0,
        )
        // Without explicit selectedKeyId, multi-key lookup refuses rather than rotating pool cursor.
        assertNull(DeepSeekApiProjection.resolveExplicitSingleKey(multiKeyConfig, selectedKeyId = null))
        assertEquals("Key B" to "sk-two", DeepSeekApiProjection.resolveExplicitSingleKey(multiKeyConfig, selectedKeyId = "k2"))
    }
}
