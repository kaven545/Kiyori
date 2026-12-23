package com.kiyori.integration.ai.accounts

import android.content.Context
import com.ai.assistance.operit.BuildConfig
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.ChatGptEligibilityMode
import com.kiyori.capability.accounts.ConnectionDirectory
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ProviderConnectionOverview
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.platform.accounts.chatgpt.ChatGptCatalogClient
import com.kiyori.platform.accounts.chatgpt.ChatGptConnectionOwner
import com.kiyori.platform.accounts.chatgpt.OkHttpChatGptOAuthClient
import com.kiyori.platform.accounts.deepseek.DeepSeekAccountBridge
import com.kiyori.platform.accounts.deepseek.LocalDshClient
import com.kiyori.platform.accounts.secure.DeviceRegistrationStore
import com.kiyori.platform.accounts.secure.GrantCoordinator
import com.kiyori.platform.accounts.secure.OidcSignatures
import kotlinx.coroutines.flow.StateFlow

/**
 * Single process-wide facade aggregating ChatGPT legacy plan and DeepSeek connection owners.
 * Owns zero credentials of its own and never copies tokens across providers.
 */
class DefaultConnectionDirectory private constructor(
    val chatGptOwner: ChatGptConnectionOwner,
    val deepSeekBridge: DeepSeekAccountBridge,
    val deepSeekApiProjection: DeepSeekApiProjection,
    internal val antigravityOwner: AntigravityAccountOwner,
) : ConnectionDirectory {

    override val chatGpt: StateFlow<ProviderConnectionOverview> = chatGptOwner.overview
    override val deepSeek: StateFlow<ProviderConnectionOverview> = deepSeekBridge.overview
    override val antigravity: StateFlow<ProviderConnectionOverview> = antigravityOwner.connectionOverview

    override fun cachedCatalog(connectionId: ConnectionId): AccountModelCatalog? =
        chatGptOwner.getCachedCatalog(connectionId)
            ?: antigravityOwner.cachedAccountModelCatalog(connectionId)

    override suspend fun selectActiveRegistration(provider: ConnectionProvider, connectionId: ConnectionId) {
        when (provider) {
            ConnectionProvider.CHATGPT -> chatGptOwner.selectActive(connectionId)
            ConnectionProvider.DEEPSEEK -> Unit
            ConnectionProvider.ANTIGRAVITY -> Unit
        }
    }

    override suspend fun signOut(provider: ConnectionProvider, connectionId: ConnectionId) {
        when (provider) {
            ConnectionProvider.CHATGPT -> chatGptOwner.signOut(connectionId)
            ConnectionProvider.DEEPSEEK -> deepSeekBridge.signOut()
            ConnectionProvider.ANTIGRAVITY -> antigravityOwner.start(com.kiyori.engine.ipc.antigravity.Operation.LOGOUT)
        }
    }

    override suspend fun removeFromDevice(provider: ConnectionProvider, connectionId: ConnectionId) {
        when (provider) {
            ConnectionProvider.CHATGPT -> chatGptOwner.removeFromDevice(connectionId)
            ConnectionProvider.DEEPSEEK -> deepSeekBridge.signOut()
            ConnectionProvider.ANTIGRAVITY -> antigravityOwner.start(com.kiyori.engine.ipc.antigravity.Operation.LOGOUT)
        }
    }

    companion object {
        @Volatile
        private var instance: DefaultConnectionDirectory? = null

        fun getInstance(context: Context): DefaultConnectionDirectory {
            val appCtx = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: run {
                    OidcSignatures.configureContext(appCtx)
                    val store = DeviceRegistrationStore(appCtx)
                    val grantCoordinator = GrantCoordinator(store)
                    val chatGptOwner = ChatGptConnectionOwner(
                        store = store,
                        grantCoordinator = grantCoordinator,
                        eligibilityMode = ChatGptEligibilityMode.parse(BuildConfig.CHATGPT_ELIGIBILITY_MODE),
                        approvedPrivateClientId = BuildConfig.CHATGPT_PRIVATE_CLIENT_ID.takeIf { it.isNotBlank() },
                        oauthClient = OkHttpChatGptOAuthClient.createWithProxy(appCtx),
                        catalogClient = ChatGptCatalogClient.createWithProxy(appCtx),
                    )
                    val deepSeekBridge = DeepSeekAccountBridge(LocalDshClient(BuildConfig.VERSION_NAME))
                    val deepSeekApiProjection = DeepSeekApiProjection(ModelConfigManager(appCtx))
                    val antigravityOwner = AntigravityAccountOwner.get(appCtx)
                    DefaultConnectionDirectory(
                        chatGptOwner = chatGptOwner,
                        deepSeekBridge = deepSeekBridge,
                        deepSeekApiProjection = deepSeekApiProjection,
                        antigravityOwner = antigravityOwner,
                    ).also { instance = it }
                }
            }
        }
    }
}
