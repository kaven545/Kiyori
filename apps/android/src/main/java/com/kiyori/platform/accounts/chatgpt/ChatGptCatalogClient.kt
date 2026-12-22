package com.kiyori.platform.accounts.chatgpt

import android.content.Context
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fetches and caches the official ChatGPT Plan model catalog from `GET https://api.openai.com/v1/models`.
 * Parses `models[]` filtering `visibility == "list"` while preserving exact server order,
 * displaying `display_name` and submitting `slug`. Never reuses the generic API `data[].id` parser.
 */
class ChatGptCatalogClient(
    private val httpClient: OkHttpClient = defaultCatalogHttpClient(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private data class CacheKey(val connectionId: ConnectionId, val grantEpoch: Long)

    private val cache = ConcurrentHashMap<CacheKey, AccountModelCatalog>()

    fun getCached(connectionId: ConnectionId, grantEpoch: Long): AccountModelCatalog? =
        cache[CacheKey(connectionId, grantEpoch)]

    fun invalidate(connectionId: ConnectionId) {
        cache.keys.filter { it.connectionId == connectionId }.forEach { cache.remove(it) }
    }

    fun fetchModels(
        connectionId: ConnectionId,
        grantEpoch: Long,
        accessToken: String,
        endpointUrl: String = MODELS_ENDPOINT,
        allowTestEndpointOverride: Boolean = false,
    ): Result<AccountModelCatalog> {
        if (!allowTestEndpointOverride) {
            validateOfficialModelsEndpoint(endpointUrl)
        }
        val request = Request.Builder()
            .url(endpointUrl)
            .get()
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ChatGptOAuthError("MODELS_HTTP_${response.code}", response.code)
                }
                val parsed = parseCatalogResponse(
                    connectionId = connectionId,
                    grantEpoch = grantEpoch,
                    rawJson = body,
                    fetchedAtMillis = clockMillis(),
                )
                cache[CacheKey(connectionId, grantEpoch)] = parsed
                parsed
            }
        }
    }

    companion object {
        const val MODELS_ENDPOINT = "https://api.openai.com/v1/models"

        fun defaultCatalogHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        fun createWithProxy(context: Context): ChatGptCatalogClient {
            val builder = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
            val routed = runCatching {
                KiyoriNetworkProxyManager.getInstance(context.applicationContext)
                    .applyDynamicRoute(builder, KiyoriNetworkModule.AI_SERVICES)
            }.getOrDefault(builder).build()
            return ChatGptCatalogClient(routed)
        }

        fun validateOfficialModelsEndpoint(url: String) {
            val uri = URI(url)
            require(
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host.equals("api.openai.com", ignoreCase = true) &&
                    (uri.port == -1 || uri.port == 443) &&
                    uri.userInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null &&
                    uri.path == "/v1/models",
            ) { "UNTRUSTED_CHATGPT_MODELS_ENDPOINT" }
        }

        fun parseCatalogResponse(
            connectionId: ConnectionId,
            grantEpoch: Long,
            rawJson: String,
            fetchedAtMillis: Long,
        ): AccountModelCatalog {
            val root = JSONObject(rawJson)
            val modelsArray = root.optJSONArray("models") ?: JSONArray()
            val entries = mutableListOf<AccountModelEntry>()
            var order = 0
            for (i in 0 until modelsArray.length()) {
                val obj = modelsArray.optJSONObject(i) ?: continue
                if (obj.optString("visibility") != "list") continue
                val slug = obj.optString("slug").trim()
                if (slug.isEmpty()) continue
                val displayName = obj.optString("display_name").trim().ifEmpty { slug }
                val effortsArray = obj.optJSONArray("supported_reasoning_levels")
                    ?: obj.optJSONArray("reasoning_efforts")
                val efforts = mutableListOf<String>()
                if (effortsArray != null) {
                    for (j in 0 until effortsArray.length()) {
                        val rawItem = effortsArray.opt(j)
                        val level = when (rawItem) {
                            is String -> rawItem
                            is JSONObject -> rawItem.optString("effort")
                            else -> ""
                        }.trim()
                        if (level.isNotEmpty()) efforts += level
                    }
                }
                val inputModalities = obj.optJSONArray("input_modalities")
                var supportsVision = false
                if (inputModalities != null) {
                    for (j in 0 until inputModalities.length()) {
                        if (inputModalities.optString(j) == "image") supportsVision = true
                    }
                }
                entries += AccountModelEntry(
                    slug = slug,
                    displayName = displayName,
                    serverOrder = order++,
                    supportedEfforts = efforts,
                    supportsTools = obj.optBoolean("supports_tools", true),
                    supportsVision = supportsVision,
                    visionDeclared = inputModalities != null,
                    searchDeclared = obj.opt("supports_web_search") is Boolean,
                    supportsWebSearch = obj.optBoolean("supports_web_search", false),
                )
            }
            val version = root.optString("catalog_version").ifBlank { "v1:${entries.size}" }
            return AccountModelCatalog(
                connectionId = connectionId,
                grantEpoch = grantEpoch,
                catalogVersion = version,
                fetchedAtMillis = fetchedAtMillis,
                models = entries,
            )
        }
    }
}
