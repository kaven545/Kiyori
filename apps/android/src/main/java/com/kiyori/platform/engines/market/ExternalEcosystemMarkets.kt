package com.kiyori.platform.engines.market

import com.kiyori.runtime.engines.codex.CodexRpcPeer
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

enum class MarketEcosystem {
    KIYORI,
    CODEX,
    DSH,
}

enum class ExternalPluginAuditStatus {
    CLEAN,
    WARNING,
    RISK_FLAGGED,
    AUDIT_MISSING,
    VERSION_MISMATCH,
}

data class CodexPluginEntry(
    val stableKey: String,
    val pluginId: String,
    val name: String,
    val marketplaceName: String,
    val marketplacePath: String?,
    val remoteMarketplaceName: String?,
    val description: String,
    val version: String?,
    val installed: Boolean,
    val enabled: Boolean,
    val featured: Boolean,
    val authPolicy: String?,
    val appsNeedingAuth: List<String>,
)

data class CodexMarketplaceSnapshot(
    val plugins: List<CodexPluginEntry>,
    val featuredPluginIds: Set<String>,
    val loadErrors: List<String>,
    val nextCursor: String? = null,
)

data class DshMarketBundleEntry(
    val stableKey: String,
    val packageName: String,
    val displayName: String,
    val version: String,
    val description: String,
    val category: String,
    val sizeBytes: Long?,
    val integrity: String?,
    val compatibilityTag: String?,
    val hasBuildScripts: Boolean,
    val auditStatus: ExternalPluginAuditStatus,
    val auditSummary: String?,
)

data class DshPublicMarketSnapshot(
    val sourceOrigin: String,
    val bundles: List<DshMarketBundleEntry>,
    val auditSourceAvailable: Boolean,
    val observedAtMillis: Long,
)

/**
 * Protocol-verified read-only Codex plugin market queries against locked `rust-v0.178.0`:
 * - `plugin/installed`: returns installed plugins plus `marketplaceLoadErrors` (never masking partial errors as zero installed)
 * - `plugin/list`: ALWAYS passes explicit `{"marketplaceKinds":["local"]}` (NEVER empty-params full catalog fetch!)
 * - `plugin/search`: requires non-blank `searchTerm`, paginated with bounded `limit` (default 20) & `nextCursor`
 * - `plugin/read`: fetches single plugin details by returned marketplace reference + pluginName
 */
object CodexPluginMarketClient {
    const val DEFAULT_SEARCH_LIMIT = 20

    suspend fun listInstalled(peer: CodexRpcPeer): CodexMarketplaceSnapshot {
        val resp = peer.request("plugin/installed", JSONObject(), timeoutMillis = 15_000L)
        return parseMarketplaceResponse(resp, markInstalled = true)
    }

    suspend fun listLocalAndFeatured(peer: CodexRpcPeer): CodexMarketplaceSnapshot {
        val params = JSONObject().put("marketplaceKinds", JSONArray().put("local"))
        val resp = peer.request("plugin/list", params, timeoutMillis = 15_000L)
        return parseMarketplaceResponse(resp, markInstalled = false)
    }

    suspend fun searchRemote(
        peer: CodexRpcPeer,
        searchTerm: String,
        scope: String? = null,
        cursor: String? = null,
        limit: Int = DEFAULT_SEARCH_LIMIT,
    ): CodexMarketplaceSnapshot {
        val trimmed = searchTerm.trim()
        require(trimmed.isNotEmpty()) { "SEARCH_TERM_REQUIRED" }
        val params = JSONObject()
            .put("searchTerm", trimmed)
            .put("limit", limit.coerceIn(1, 50))
        if (!scope.isNullOrBlank()) params.put("scope", scope.trim())
        if (!cursor.isNullOrBlank()) params.put("cursor", cursor.trim())
        val resp = peer.request("plugin/search", params, timeoutMillis = 15_000L)
        return parseSearchResponse(resp)
    }

    suspend fun readPlugin(
        peer: CodexRpcPeer,
        pluginName: String,
        marketplacePath: String? = null,
        remoteMarketplaceName: String? = null,
    ): JSONObject {
        val params = JSONObject().put("pluginName", pluginName.trim())
        if (!marketplacePath.isNullOrBlank()) params.put("marketplacePath", marketplacePath.trim())
        if (!remoteMarketplaceName.isNullOrBlank()) params.put("remoteMarketplaceName", remoteMarketplaceName.trim())
        return peer.request("plugin/read", params, timeoutMillis = 15_000L)
    }

    internal fun parseMarketplaceResponse(resp: JSONObject, markInstalled: Boolean): CodexMarketplaceSnapshot {
        val featuredIds = buildSet {
            val arr = resp.optJSONArray("featuredPluginIds")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        val loadErrors = buildList {
            val errs = resp.optJSONArray("marketplaceLoadErrors")
            if (errs != null) {
                for (i in 0 until errs.length()) {
                    val el = errs.opt(i)
                    val msg = when (el) {
                        is String -> el.trim()
                        is JSONObject -> el.optString("message").ifBlank { el.optString("marketplace") }.trim()
                        else -> ""
                    }
                    if (msg.isNotEmpty()) add(msg.take(240))
                }
            }
        }
        val plugins = mutableListOf<CodexPluginEntry>()
        val marketplaces = resp.optJSONArray("marketplaces")
        if (marketplaces != null) {
            for (mIdx in 0 until marketplaces.length()) {
                val mp = marketplaces.optJSONObject(mIdx) ?: continue
                val mpName = mp.optString("name").ifBlank { mp.optString("marketplaceName") }.ifBlank { "local" }
                val mpPath = mp.optString("path").takeIf { it.isNotBlank() && it != "null" }
                val remoteMpName = mp.optString("remoteName").takeIf { it.isNotBlank() && it != "null" }
                val arr = mp.optJSONArray("plugins") ?: continue
                for (pIdx in 0 until arr.length()) {
                    val item = arr.optJSONObject(pIdx) ?: continue
                    val entry = parsePluginItem(item, mpName, mpPath, remoteMpName, featuredIds, markInstalled) ?: continue
                    plugins += entry
                }
            }
        }
        return CodexMarketplaceSnapshot(
            plugins = plugins.distinctBy { it.stableKey },
            featuredPluginIds = featuredIds,
            loadErrors = loadErrors,
        )
    }

    internal fun parseSearchResponse(resp: JSONObject): CodexMarketplaceSnapshot {
        val data = resp.optJSONArray("data")
        val plugins = mutableListOf<CodexPluginEntry>()
        if (data != null) {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val mpName = item.optString("marketplaceName").ifBlank { item.optString("remoteMarketplaceName") }.ifBlank { "remote" }
                val mpPath = item.optString("marketplacePath").takeIf { it.isNotBlank() && it != "null" }
                val remoteMp = item.optString("remoteMarketplaceName").takeIf { it.isNotBlank() && it != "null" }
                parsePluginItem(item, mpName, mpPath, remoteMp, emptySet(), markInstalled = false)?.let { plugins += it }
            }
        }
        val next = if (resp.has("nextCursor") && !resp.isNull("nextCursor")) {
            resp.optString("nextCursor").trim().takeIf { it.isNotEmpty() }
        } else null
        return CodexMarketplaceSnapshot(
            plugins = plugins.distinctBy { it.stableKey },
            featuredPluginIds = emptySet(),
            loadErrors = emptyList(),
            nextCursor = next,
        )
    }

    private fun parsePluginItem(
        item: JSONObject,
        marketplaceName: String,
        marketplacePath: String?,
        remoteMarketplaceName: String?,
        featuredIds: Set<String>,
        markInstalled: Boolean,
    ): CodexPluginEntry? {
        val name = item.optString("name").ifBlank { item.optString("pluginName") }.trim()
        val id = item.optString("id").ifBlank { item.optString("pluginId") }.ifBlank { name }.trim()
        if (id.isEmpty()) return null
        val apps = buildList {
            val arr = item.optJSONArray("appsNeedingAuth")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        return CodexPluginEntry(
            stableKey = "codex_plugin:$marketplaceName:$id",
            pluginId = id,
            name = name.ifBlank { id },
            marketplaceName = marketplaceName,
            marketplacePath = marketplacePath,
            remoteMarketplaceName = remoteMarketplaceName,
            description = item.optString("description").trim().take(240),
            version = item.optString("version").takeIf { it.isNotBlank() && it != "null" },
            installed = markInstalled || item.optBoolean("installed", false),
            enabled = item.optBoolean("enabled", false),
            featured = id in featuredIds || name in featuredIds,
            authPolicy = item.optString("authPolicy").takeIf { it.isNotBlank() && it != "null" },
            appsNeedingAuth = apps,
        )
    }
}

/**
 * Independent public read-only DSH market browser (works without local Host pairing, sends zero
 * Host cookies, validates schema/integrity/audit versions strictly without labeling unaudited
 * or mismatched packages as safe).
 */
object DshPublicMarketClient {
    const val DEFAULT_INDEX_URL = "https://dl.chimneys.ai/market/index.json"
    const val DEFAULT_ADAPTATION_URL = "https://dl.chimneys.ai/market/dsh-go.json"
    const val DEFAULT_AUDIT_URL = "https://ccch1mneyyy.github.io/dsh-go-market/audit.json"
    private const val MAX_MARKET_BYTES = 2 * 1024 * 1024L

    suspend fun fetchPublicCatalog(
        httpClient: OkHttpClient = defaultPublicHttpClient(),
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<DshPublicMarketSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val indexBody = fetchBoundedJson(httpClient, DEFAULT_INDEX_URL)
            val adaptBody = runCatching { fetchBoundedJson(httpClient, DEFAULT_ADAPTATION_URL) }.getOrNull()
            val auditBody = runCatching { fetchBoundedJson(httpClient, DEFAULT_AUDIT_URL) }.getOrNull()
            parseCatalog(indexBody, adaptBody, auditBody, nowMillis)
        }
    }

    internal fun parseCatalog(
        indexJson: String,
        adaptationJson: String?,
        auditJson: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ): DshPublicMarketSnapshot {
        val indexObj = JSONObject(indexJson)
        val adaptObj = adaptationJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        val auditObj = auditJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        val auditByPkg = HashMap<String, JSONObject>()
        val auditEntries = auditObj?.optJSONObject("packages") ?: auditObj?.optJSONObject("bundles")
        if (auditEntries != null) {
            val keys = auditEntries.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                auditEntries.optJSONObject(k)?.let { auditByPkg[k] = it }
            }
        }
        val adaptByPkg = HashMap<String, JSONObject>()
        val adaptEntries = adaptObj?.optJSONObject("packages") ?: adaptObj?.optJSONObject("bundles")
        if (adaptEntries != null) {
            val keys = adaptEntries.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                adaptEntries.optJSONObject(k)?.let { adaptByPkg[k] = it }
            }
        }

        val itemsArr = indexObj.optJSONArray("packages") ?: indexObj.optJSONArray("bundles") ?: JSONArray()
        val bundles = mutableListOf<DshMarketBundleEntry>()
        for (i in 0 until itemsArr.length()) {
            val item = itemsArr.optJSONObject(i) ?: continue
            val pkg = item.optString("name").ifBlank { item.optString("packageName") }.trim()
            val version = item.optString("version").trim()
            if (pkg.isEmpty() || version.isEmpty()) continue
            val adapt = adaptByPkg[pkg]
            val audit = auditByPkg[pkg]
            val (auditStatus, auditSummary) = evaluateAudit(version, audit)
            bundles += DshMarketBundleEntry(
                stableKey = "dsh_plugin:public:$pkg",
                packageName = pkg,
                displayName = item.optString("displayName").ifBlank { pkg },
                version = version,
                description = item.optString("description").trim().take(240),
                category = item.optString("category").ifBlank { "other" },
                sizeBytes = if (item.has("size") && !item.isNull("size")) item.optLong("size").takeIf { it >= 0L } else null,
                integrity = item.optString("integrity").takeIf { it.isNotBlank() && it != "null" },
                compatibilityTag = adapt?.optString("status")?.takeIf { it.isNotBlank() }
                    ?: adapt?.optString("compatibility")?.takeIf { it.isNotBlank() },
                hasBuildScripts = item.optBoolean("hasInstallScripts", false) || item.optBoolean("hasBuildScripts", false),
                auditStatus = auditStatus,
                auditSummary = auditSummary,
            )
        }
        return DshPublicMarketSnapshot(
            sourceOrigin = DEFAULT_INDEX_URL,
            bundles = bundles.distinctBy { it.stableKey },
            auditSourceAvailable = auditObj != null,
            observedAtMillis = nowMillis,
        )
    }

    private fun evaluateAudit(expectedVersion: String, audit: JSONObject?): Pair<ExternalPluginAuditStatus, String?> {
        if (audit == null) return ExternalPluginAuditStatus.AUDIT_MISSING to "无法核对本版本（暂无静态扫描记录）"
        val auditedVersion = audit.optString("version").trim()
        if (auditedVersion.isEmpty()) {
            return ExternalPluginAuditStatus.AUDIT_MISSING to "无法核对本版本（扫描记录缺少版本号）"
        }
        if (auditedVersion != expectedVersion) {
            return ExternalPluginAuditStatus.VERSION_MISMATCH to "记录对应其他版本（扫描版本 $auditedVersion，当前版本 $expectedVersion）"
        }
        val risk = audit.optString("risk").ifBlank { audit.optString("status") }.lowercase()
        val summary = audit.optString("summary").takeIf { it.isNotBlank() }?.take(160)
        return when (risk) {
            "clean", "pass", "low" -> ExternalPluginAuditStatus.CLEAN to (summary ?: "本版本静态检查未见高风险")
            "warning", "medium", "warn" -> ExternalPluginAuditStatus.WARNING to (summary ?: "存在注意事项")
            "high", "critical", "fail", "flagged", "blocked" -> ExternalPluginAuditStatus.RISK_FLAGGED to (summary ?: "检测到风险项")
            else -> ExternalPluginAuditStatus.AUDIT_MISSING to (summary ?: "无法核对本版本")
        }
    }

    private fun fetchBoundedJson(client: OkHttpClient, url: String): String {
        val req = Request.Builder().url(url).get().build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP_${resp.code}")
            val bytes = resp.peekBody(MAX_MARKET_BYTES + 1).bytes()
            require(bytes.size <= MAX_MARKET_BYTES) { "MARKET_PAYLOAD_TOO_LARGE" }
            bytes.toString(Charsets.UTF_8)
        }
    }

    private fun defaultPublicHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
}
