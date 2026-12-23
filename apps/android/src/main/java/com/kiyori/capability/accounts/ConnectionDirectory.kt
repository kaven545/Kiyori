package com.kiyori.capability.accounts

import kotlinx.coroutines.flow.StateFlow

/**
 * Unified read-only directory aggregating ChatGPT legacy plan and DeepSeek connection owners
 * while delegating all mutations to their sole owners. Never exposes raw access or refresh tokens.
 */
interface ConnectionDirectory {
    val chatGpt: StateFlow<ProviderConnectionOverview>
    val deepSeek: StateFlow<ProviderConnectionOverview>

    fun overviewFor(provider: ConnectionProvider): StateFlow<ProviderConnectionOverview> =
        when (provider) {
            ConnectionProvider.CHATGPT -> chatGpt
            ConnectionProvider.DEEPSEEK -> deepSeek
        }

    fun cachedCatalog(connectionId: ConnectionId): AccountModelCatalog?

    suspend fun selectActiveRegistration(provider: ConnectionProvider, connectionId: ConnectionId)

    suspend fun signOut(provider: ConnectionProvider, connectionId: ConnectionId)

    suspend fun removeFromDevice(provider: ConnectionProvider, connectionId: ConnectionId)
}
