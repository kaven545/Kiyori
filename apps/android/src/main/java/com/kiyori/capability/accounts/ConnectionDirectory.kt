package com.kiyori.capability.accounts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Unified read-only directory aggregating ChatGPT legacy plan, DeepSeek, and Antigravity
 * connection owners while delegating all mutations to their sole owners. Never exposes raw
 * access or refresh tokens.
 */
interface ConnectionDirectory {
    val chatGpt: StateFlow<ProviderConnectionOverview>
    val deepSeek: StateFlow<ProviderConnectionOverview>
    val antigravity: StateFlow<ProviderConnectionOverview>
        get() = MutableStateFlow(
            ProviderConnectionOverview(
                provider = ConnectionProvider.ANTIGRAVITY,
                registrations = emptyList(),
                activeConnectionId = null,
                attempt = AttemptState.IDLE,
                health = HealthState.UNKNOWN,
                hostAvailable = false,
            ),
        )

    fun overviewFor(provider: ConnectionProvider): StateFlow<ProviderConnectionOverview> =
        when (provider) {
            ConnectionProvider.CHATGPT -> chatGpt
            ConnectionProvider.DEEPSEEK -> deepSeek
            ConnectionProvider.ANTIGRAVITY -> antigravity
        }

    fun cachedCatalog(connectionId: ConnectionId): AccountModelCatalog?

    suspend fun selectActiveRegistration(provider: ConnectionProvider, connectionId: ConnectionId)

    suspend fun signOut(provider: ConnectionProvider, connectionId: ConnectionId)

    suspend fun removeFromDevice(provider: ConnectionProvider, connectionId: ConnectionId)
}
