package com.kiyori.integration.ai.accounts

import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.kiyori.capability.accounts.DeepSeekApiConfigSummary
import com.kiyori.capability.accounts.DeepSeekBalanceEntry
import com.kiyori.capability.accounts.DeepSeekBalanceSnapshot
import com.kiyori.data.preferences.ModelConfigManager
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Read-only projection of existing DeepSeek API Key configurations owned by [ModelConfigManager].
 * Never mutates key pool cursors (`currentKeyIndex`), never sends third-party relay keys to
 * `api.deepseek.com`, and never fabricates a logged-in DeepSeek account from an API key.
 */
class DeepSeekApiProjection(
    private val modelConfigManager: ModelConfigManager?,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    suspend fun listConfigs(): List<DeepSeekApiConfigSummary> {
        val manager = modelConfigManager ?: return emptyList()
        val ids = manager.configListFlow.first()
        val result = mutableListOf<DeepSeekApiConfigSummary>()
        for (id in ids) {
            val config = runCatching { manager.getModelConfigFlow(id).first() }.getOrNull() ?: continue
            val hasKey = if (config.useMultipleApiKeys) config.apiKeyPool.any { it.isEnabled && it.key.isNotBlank() }
                else config.apiKey.isNotBlank()
            if (isOfficialDeepSeekEndpoint(config.apiEndpoint) && hasKey) {
                result += toSummary(config)
            }
        }
        return result
    }

    /**
     * Queries `GET https://api.deepseek.com/user/balance` using ONLY the explicitly chosen single key.
     * Refuses third-party relay endpoints and multi-key configs unless a specific `keyId` is selected.
     */
    suspend fun queryOfficialBalance(
        config: ModelConfigData,
        selectedKeyId: String? = null,
        endpointOverrideForTest: String? = null,
    ): Result<DeepSeekBalanceSnapshot> = withContext(Dispatchers.IO) {
        if (endpointOverrideForTest == null && !isOfficialDeepSeekEndpoint(config.apiEndpoint)) {
            return@withContext Result.failure(IllegalArgumentException("NON_OFFICIAL_DEEPSEEK_ENDPOINT"))
        }
        val (keyLabel, rawKey) = resolveExplicitSingleKey(config, selectedKeyId)
            ?: return@withContext Result.failure(IllegalArgumentException("EXPLICIT_SINGLE_KEY_REQUIRED"))
        val targetUrl = endpointOverrideForTest ?: OFFICIAL_BALANCE_URL
        val request = Request.Builder()
            .url(targetUrl)
            .get()
            .header("Authorization", "Bearer $rawKey")
            .header("Accept", "application/json")
            .build()
        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("DEEPSEEK_BALANCE_HTTP_${response.code}")
                }
                parseBalanceJson(sourceLabel = keyLabel, rawJson = body, fetchedAtMillis = clockMillis())
            }
        }
    }

    suspend fun verifyOfficialModels(
        config: ModelConfigData,
        selectedKeyId: String? = null,
        endpointOverrideForTest: String? = null,
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (endpointOverrideForTest == null && !isOfficialDeepSeekEndpoint(config.apiEndpoint)) {
            return@withContext Result.failure(IllegalArgumentException("NON_OFFICIAL_DEEPSEEK_ENDPOINT"))
        }
        val (_, rawKey) = resolveExplicitSingleKey(config, selectedKeyId)
            ?: return@withContext Result.failure(IllegalArgumentException("EXPLICIT_SINGLE_KEY_REQUIRED"))
        val targetUrl = endpointOverrideForTest ?: OFFICIAL_MODELS_URL
        val request = Request.Builder()
            .url(targetUrl)
            .get()
            .header("Authorization", "Bearer $rawKey")
            .header("Accept", "application/json")
            .build()
        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("DEEPSEEK_MODELS_HTTP_${response.code}")
                }
                val data = JSONObject(body).optJSONArray("data")
                buildList {
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                            if (id.isNotEmpty()) add(id)
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val OFFICIAL_MODELS_URL = "https://api.deepseek.com/models"
        const val OFFICIAL_BALANCE_URL = "https://api.deepseek.com/user/balance"

        fun isDeepSeekConfig(config: ModelConfigData): Boolean {
            if (config.apiProviderType == ApiProviderType.DEEPSEEK) return true
            return isOfficialDeepSeekEndpoint(config.apiEndpoint)
        }

        fun isOfficialDeepSeekEndpoint(endpoint: String): Boolean {
            return runCatching {
                val uri = URI(endpoint.trim())
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host.equals("api.deepseek.com", ignoreCase = true) &&
                    (uri.port == -1 || uri.port == 443) &&
                    uri.userInfo == null
            }.getOrDefault(false)
        }

        fun toSummary(config: ModelConfigData): DeepSeekApiConfigSummary {
            val enabledKeys = if (config.useMultipleApiKeys) {
                config.apiKeyPool.filter { it.isEnabled && it.key.isNotBlank() }.map { entry ->
                    entry.id to (entry.name.ifBlank { "Key ${entry.id.take(6)}" })
                }
            } else {
                emptyList()
            }
            return DeepSeekApiConfigSummary(
                configId = config.id,
                name = config.name.ifBlank { "DeepSeek" },
                endpoint = "api.deepseek.com",
                modelNames = config.modelName.split(',').map(String::trim).filter(String::isNotEmpty),
                isOfficialEndpoint = isOfficialDeepSeekEndpoint(config.apiEndpoint),
                hasMultipleKeys = config.useMultipleApiKeys && enabledKeys.size > 1,
                enabledKeyLabels = enabledKeys,
            )
        }

        internal fun resolveExplicitSingleKey(
            config: ModelConfigData,
            selectedKeyId: String?,
        ): Pair<String, String>? {
            if (!config.useMultipleApiKeys) {
                val key = config.apiKey.trim()
                return if (key.isNotEmpty()) config.name.ifBlank { "DeepSeek API" } to key else null
            }
            val enabled = config.apiKeyPool.filter { it.isEnabled && it.key.isNotBlank() }
            if (selectedKeyId.isNullOrBlank()) {
                return if (enabled.size == 1) {
                    val only = enabled.single()
                    only.name.ifBlank { config.name } to only.key.trim()
                } else {
                    null
                }
            }
            val matched = enabled.firstOrNull { it.id == selectedKeyId } ?: return null
            return matched.name.ifBlank { "Key ${matched.id.take(6)}" } to matched.key.trim()
        }

        internal fun parseBalanceJson(
            sourceLabel: String,
            rawJson: String,
            fetchedAtMillis: Long,
        ): DeepSeekBalanceSnapshot {
            val root = JSONObject(rawJson)
            val available = root.optBoolean("is_available", false)
            val infos = root.optJSONArray("balance_infos")
            val entries = buildList {
                if (infos != null) {
                    for (i in 0 until infos.length()) {
                        val item = infos.optJSONObject(i) ?: continue
                        add(
                            DeepSeekBalanceEntry(
                                currency = item.optString("currency", "CNY"),
                                totalBalance = item.optString("total_balance", "--"),
                                grantedBalance = item.optString("granted_balance", "--"),
                                toppedUpBalance = item.optString("topped_up_balance", "--"),
                            ),
                        )
                    }
                }
            }
            return DeepSeekBalanceSnapshot(
                sourceLabel = sourceLabel,
                available = available,
                entries = entries,
                fetchedAtMillis = fetchedAtMillis,
            )
        }
    }
}
