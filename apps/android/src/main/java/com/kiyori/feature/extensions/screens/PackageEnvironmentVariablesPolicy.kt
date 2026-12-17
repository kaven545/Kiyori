package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.EnvVarConsumer
import com.ai.assistance.operit.core.tools.EnvVarInputType
import com.ai.assistance.operit.core.tools.EnvVarScope
import com.kiyori.data.preferences.EnvironmentValueEdit
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchException
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchPolicy
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchException
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchPolicy

internal fun packageEnvironmentEdits(
    original: Map<PackageEnvironmentVariableKey, String>,
    edited: Map<PackageEnvironmentVariableKey, String>,
): Map<PackageEnvironmentVariableKey, EnvironmentValueEdit> =
    original.mapNotNull { (key, value) ->
        val desired = edited[key] ?: value
        if (value.ifBlank { "" } == desired.ifBlank { "" }) null
        else key to EnvironmentValueEdit(value, desired)
    }.toMap()

/** 只影响已知宿主搜索字段的显示，不改变环境变量身份、持久化或凭据消费者。 */
internal data class SearchEnvironmentField(val section: Int, val zh: String, val en: String)

internal fun searchEnvironmentField(owner: String?, name: String): SearchEnvironmentField? =
    when (owner) {
        "com.kiyori.openai_web_search" ->
            searchEnvironmentFields[name.removePrefix("OPENAI_WEB_SEARCH_")]

        "com.kiyori.deepseek_web_search" ->
            deepSeekSearchEnvironmentFields[name.removePrefix("DEEPSEEK_WEB_SEARCH_")]

        else -> null
    }

private val searchEnvironmentFields = mapOf(
    "RESPONSES_ENDPOINT" to SearchEnvironmentField(0, "服务地址", "Service endpoint"),
    "MODEL" to SearchEnvironmentField(0, "搜索模型", "Search model"),
    "API_KEY" to SearchEnvironmentField(0, "API 密钥", "API key"),
    "EXTERNAL_WEB_ACCESS" to SearchEnvironmentField(1, "实时联网", "Live web access"),
    "CONTEXT_SIZE" to SearchEnvironmentField(1, "搜索上下文", "Search context"),
    "REASONING_EFFORT" to SearchEnvironmentField(1, "推理强度", "Reasoning effort"),
    "MAX_OUTPUT_TOKENS" to SearchEnvironmentField(1, "最大输出 token", "Maximum output tokens"),
    "RETURN_TOKEN_BUDGET" to SearchEnvironmentField(1, "搜索返回预算", "Search return budget"),
    "ADDITIONAL_INSTRUCTIONS" to SearchEnvironmentField(1, "补充搜索说明", "Additional instructions"),
    "ALLOWED_DOMAINS_JSON" to SearchEnvironmentField(2, "限定域名", "Allowed domains"),
    "BLOCKED_DOMAINS_JSON" to SearchEnvironmentField(2, "屏蔽域名", "Blocked domains"),
    "LOCATION_JSON" to SearchEnvironmentField(2, "大致位置（按次启用）", "Approximate location (opt in per query)"),
    "QUEUE_TIMEOUT_SECONDS" to SearchEnvironmentField(3, "排队超时（秒）", "Queue timeout (seconds)"),
    "TIMEOUT_SECONDS" to SearchEnvironmentField(3, "请求超时（秒）", "Request timeout (seconds)"),
    "MAX_CONCURRENT_REQUESTS" to SearchEnvironmentField(3, "最大并发请求", "Maximum concurrent requests"),
    "REQUESTS_PER_MINUTE" to SearchEnvironmentField(3, "每分钟请求上限", "Requests per minute"),
    "AUTH_HEADER_NAME" to SearchEnvironmentField(4, "认证请求头名称", "Authentication header name"),
    "AUTH_SCHEME" to SearchEnvironmentField(4, "认证前缀", "Authentication scheme"),
    "EXTRA_HEADERS_JSON" to SearchEnvironmentField(4, "附加请求头", "Additional headers"),
)

private val deepSeekSearchEnvironmentFields = mapOf(
    "ENDPOINT" to SearchEnvironmentField(0, "服务地址", "Service endpoint"),
    "API_KEY" to SearchEnvironmentField(0, "API 密钥", "API key"),
    "DEFAULT_COUNT" to SearchEnvironmentField(1, "默认结果数", "Default result count"),
    "NEED_CONTENT" to SearchEnvironmentField(1, "是否取正文", "Fetch page content"),
    "TIMEOUT_SECONDS" to SearchEnvironmentField(3, "超时（秒）", "Timeout (seconds)"),
)

private val searchGlobalEnvironmentFields = mapOf(
    "BRAVE_SEARCH_API_KEYS" to SearchEnvironmentField(0, "搜索 API 密钥池", "Search API keys"),
    "BRAVE_ANSWERS_API_KEYS" to SearchEnvironmentField(0, "Answers 密钥池", "Answers API keys"),
    "BRAVE_SUGGEST_API_KEYS" to SearchEnvironmentField(0, "联想词密钥池", "Autosuggest API keys"),
    "BRAVE_SPELLCHECK_API_KEYS" to SearchEnvironmentField(0, "拼写检查密钥池", "Spellcheck API keys"),
    "SERPAPI_API_KEYS" to SearchEnvironmentField(0, "SerpApi 密钥池", "SerpApi API keys"),
    "TAVILY_API_KEYS" to SearchEnvironmentField(0, "Tavily 密钥池", "Tavily API keys"),
    "ZHIPU_SEARCH_API_KEYS" to SearchEnvironmentField(0, "智谱搜索密钥池", "Zhipu Search API keys"),
)

internal fun searchGlobalEnvironmentField(name: String): SearchEnvironmentField? =
    searchGlobalEnvironmentFields[name]

internal sealed interface SearchEndpointPreview {
    data class Valid(val normalizedUrl: String) : SearchEndpointPreview
    data class Invalid(val message: String) : SearchEndpointPreview
}

/**
 * Computes a live preview of the canonical request URL for OpenAI / DeepSeek search endpoints,
 * reusing the exact host policy normalizers so UI feedback never drifts from runtime dispatch.
 */
internal fun previewNormalizedSearchEndpoint(
    ownerPackageName: String?,
    variableName: String,
    rawValue: String,
): SearchEndpointPreview? =
    when {
        ownerPackageName == OpenAIHostedWebSearchContract.TOOLPKG_ID &&
            variableName == OpenAIHostedWebSearchContract.ENV_RESPONSES_ENDPOINT -> {
            val trimmed = rawValue.trim()
            if (trimmed.isEmpty()) {
                null
            } else {
                try {
                    SearchEndpointPreview.Valid(
                        OpenAIHostedWebSearchPolicy.normalizeResponsesEndpoint(trimmed)
                    )
                } catch (error: OpenAIHostedWebSearchException) {
                    SearchEndpointPreview.Invalid(error.message)
                }
            }
        }

        ownerPackageName == DeepSeekWebSearchContract.TOOLPKG_ID &&
            variableName == DeepSeekWebSearchContract.ENV_ENDPOINT -> {
            try {
                SearchEndpointPreview.Valid(
                    DeepSeekWebSearchPolicy.normalizeEndpoint(rawValue)
                )
            } catch (error: DeepSeekWebSearchException) {
                SearchEndpointPreview.Invalid(error.message)
            }
        }

        else -> null
    }

internal fun countConfiguredMultiKeys(variableName: String, rawValue: String): Int? {
    if (!variableName.endsWith("_API_KEYS")) return null
    val distinctKeys =
        rawValue
            .split(",")
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
    return distinctKeys.size
}

internal data class PackageEnvironmentVariableKey(
    val packageName: String,
    val variableName: String,
    val scope: EnvVarScope,
) {
    init {
        require(variableName.isNotBlank()) { "Environment variable name must not be blank" }
        if (scope == EnvVarScope.PACKAGE) {
            require(packageName.isNotBlank()) {
                "Package-scoped environment variables require a package name"
            }
        }
    }

    val ownerPackageName: String?
        get() = packageName.takeIf { scope == EnvVarScope.PACKAGE }

    companion object {
        fun global(variableName: String): PackageEnvironmentVariableKey =
            PackageEnvironmentVariableKey(
                packageName = "",
                variableName = variableName,
                scope = EnvVarScope.GLOBAL,
            )

        fun packageScoped(
            packageName: String,
            variableName: String,
        ): PackageEnvironmentVariableKey =
            PackageEnvironmentVariableKey(
                packageName = packageName,
                variableName = variableName,
                scope = EnvVarScope.PACKAGE,
            )
    }
}

internal data class PackageEnvironmentVariableItem(
    val key: PackageEnvironmentVariableKey,
    val name: String,
    val description: String,
    val required: Boolean,
    val defaultValue: String?,
    val sensitive: Boolean,
    val consumer: EnvVarConsumer,
    val inputType: EnvVarInputType,
    val allowedValues: List<String>,
)

internal data class PackageEnvironmentVariableGroup(
    val packageName: String,
    val displayName: String,
    val categoryKey: String,
    val categoryLabel: String,
    val variables: List<PackageEnvironmentVariableItem>,
)

internal data class PackageEnvironmentVariableCategory(
    val key: String,
    val label: String,
    val packageCount: Int,
)

internal fun normalizePackageEnvironmentCategoryLabel(category: String): String =
    normalizePackageCategoryLabel(category)

internal fun packageEnvironmentCategoryKey(categoryLabel: String): String =
    packageCategoryKey(categoryLabel)

internal fun sortPackageEnvironmentVariableGroups(
    groups: List<PackageEnvironmentVariableGroup>,
): List<PackageEnvironmentVariableGroup> =
    groups.sortedWith(
        packageCategoryAndDisplayNameComparator(
            categorySelector = PackageEnvironmentVariableGroup::categoryLabel,
            displayNameSelector = PackageEnvironmentVariableGroup::displayName,
            internalNameSelector = PackageEnvironmentVariableGroup::packageName,
        ),
    )

internal fun buildPackageEnvironmentCategories(
    groups: List<PackageEnvironmentVariableGroup>,
): List<PackageEnvironmentVariableCategory> {
    val categoryComparator = packageCategoryComparator()
    return groups
        .groupBy { group -> group.categoryKey }
        .map { (key, categoryGroups) ->
            PackageEnvironmentVariableCategory(
                key = key,
                label = categoryGroups.first().categoryLabel,
                packageCount = categoryGroups.size,
            )
        }
        .sortedWith(
            Comparator { left, right ->
                categoryComparator.compare(left.label, right.label)
            },
        )
}

internal fun filterPackageEnvironmentVariableGroups(
    groups: List<PackageEnvironmentVariableGroup>,
    selectedCategoryKey: String?,
    query: String,
): List<PackageEnvironmentVariableGroup> {
    val normalizedQuery = query.trim()
    return groups.mapNotNull { group ->
        if (
            selectedCategoryKey != null &&
                group.categoryKey != selectedCategoryKey
        ) {
            return@mapNotNull null
        }

        if (normalizedQuery.isBlank()) {
            return@mapNotNull group
        }

        val packageMatches =
            group.displayName.contains(normalizedQuery, ignoreCase = true) ||
                group.packageName.contains(normalizedQuery, ignoreCase = true)
        val matchingVariables =
            if (packageMatches) {
                group.variables
            } else {
                group.variables.filter { variable ->
                    variable.name.contains(normalizedQuery, ignoreCase = true) ||
                        variable.description.contains(normalizedQuery, ignoreCase = true)
                }
            }

        group.copy(variables = matchingVariables).takeIf { filtered ->
            filtered.variables.isNotEmpty()
        }
    }
}

internal fun initialExpandedPackageNames(
    groups: List<PackageEnvironmentVariableGroup>,
    values: Map<PackageEnvironmentVariableKey, String>,
): Set<String> =
    groups
        .filter { group ->
            group.variables.any { variable ->
                variable.required && values[variable.key].isNullOrBlank()
            }
        }
        .mapTo(linkedSetOf()) { group -> group.packageName }

internal fun distinctPackageEnvironmentVariableKeys(
    groups: List<PackageEnvironmentVariableGroup>,
): List<PackageEnvironmentVariableKey> =
    groups
        .asSequence()
        .flatMap { group -> group.variables.asSequence() }
        .map { variable -> variable.key }
        .distinct()
        .sortedWith(
            compareBy<PackageEnvironmentVariableKey>(
                { key -> key.scope.ordinal },
                { key -> key.packageName },
                { key -> key.variableName },
            ),
        )
        .toList()

internal fun resolvePackageEnvironmentDrawerPartialVisibleFraction(
    widthDp: Float,
    heightDp: Float,
): Float {
    require(widthDp > 0f) { "widthDp must be positive" }
    require(heightDp > 0f) { "heightDp must be positive" }

    return when {
        widthDp < 600f -> if (widthDp > heightDp) 0.78f else 0.64f
        widthDp < 840f -> 0.68f
        else -> 0.72f
    }
}
