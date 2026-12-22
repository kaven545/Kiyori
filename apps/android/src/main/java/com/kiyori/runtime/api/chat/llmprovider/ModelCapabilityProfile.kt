package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.platform.ai.KiyoriResponsesCore
import java.net.URI
import org.json.JSONObject

enum class ReasoningEffortValue(val wireValue: String) {
    NONE("none"),
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    XHIGH("xhigh"),
    MAX("max"),
}

enum class ReasoningWireFormat {
    NONE,
    CHAT_COMPLETIONS,
    RESPONSES,
}

enum class ProviderContractAuthority {
    OPENAI_OFFICIAL,
    OPENAI_COMPATIBLE,
    NOT_APPLICABLE,
}

enum class ReasoningSummaryCapability {
    NONE,
    OPENAI_AUTO,
}

enum class ReasoningReplayCapability {
    NONE,
    OPENAI_ENCRYPTED_CONTENT,
}

enum class ExecutionPersistenceCapability {
    NONE,
    RESPONSES_AT_MOST_ONCE,
    OPENAI_BACKGROUND_SEQUENCE_RESUME,
}

enum class PromptCacheCapability {
    NONE,
    OPENAI_PROMPT_CACHE_KEY,
}

enum class ToolSchemaCapability {
    BASELINE,
    STRICT_WHEN_SCHEMA_COMPATIBLE,
}

enum class ToolDiscoveryCapability {
    EAGER_ONLY,
    OPENAI_TOOL_SEARCH,
}

data class ModelCapabilityProfile(
    val profileId: String,
    val modelFamily: String,
    val providerContractAuthority: ProviderContractAuthority,
    val reasoningWireFormat: ReasoningWireFormat,
    val supportedReasoningEfforts: Set<ReasoningEffortValue>,
    val qualityLevelToReasoningEffort: List<ReasoningEffortValue> = emptyList(),
    val reasoningSummary: ReasoningSummaryCapability,
    val reasoningReplay: ReasoningReplayCapability,
    val executionPersistence: ExecutionPersistenceCapability,
    val promptCache: PromptCacheCapability,
    val promptCacheNamespace: String?,
    val toolSchema: ToolSchemaCapability,
    val toolDiscovery: ToolDiscoveryCapability,
    val supportsDisabledThinking: Boolean = true,
    val constrainedSampling: Boolean = false,
) {
    init {
        require(profileId.isNotBlank()) { "profileId must not be blank" }
        require(modelFamily.isNotBlank()) { "modelFamily must not be blank" }
        require(
            reasoningWireFormat != ReasoningWireFormat.NONE ||
                supportedReasoningEfforts.isEmpty()
        ) {
            "A model without a reasoning wire format cannot declare reasoning efforts"
        }
        require(
            supportedReasoningEfforts.isEmpty() ||
                qualityLevelToReasoningEffort.size == UserExecutionIntent.MAX_QUALITY_LEVEL
        ) {
            "Reasoning profiles must define one wire mapping for every user quality level"
        }
        require(qualityLevelToReasoningEffort.all(supportedReasoningEfforts::contains)) {
            "Reasoning quality mapping contains an unsupported wire value"
        }
        require(
            reasoningSummary == ReasoningSummaryCapability.NONE ||
                reasoningWireFormat == ReasoningWireFormat.RESPONSES
        ) {
            "Reasoning summaries require the Responses wire format"
        }
        require(
            reasoningReplay == ReasoningReplayCapability.NONE ||
                reasoningWireFormat == ReasoningWireFormat.RESPONSES
        ) {
            "Encrypted reasoning replay requires the Responses wire format"
        }
        require(
            promptCache != PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY ||
                !promptCacheNamespace.isNullOrBlank()
        ) {
            "Prompt-cache profiles must declare a namespace"
        }
    }

    fun reasoningEffortForQualityLevel(level: Int): ReasoningEffortValue {
        require(level in UserExecutionIntent.MIN_QUALITY_LEVEL..UserExecutionIntent.MAX_QUALITY_LEVEL) {
            "thinkingQualityLevel must be in ${UserExecutionIntent.MIN_QUALITY_LEVEL}..${UserExecutionIntent.MAX_QUALITY_LEVEL}"
        }
        return requireNotNull(qualityLevelToReasoningEffort.getOrNull(level - 1)) {
            "Profile $profileId does not declare reasoning mapping for quality level $level"
        }
    }

    val supportsReasoning: Boolean
        get() = reasoningWireFormat != ReasoningWireFormat.NONE && supportedReasoningEfforts.isNotEmpty()

    /** 按思考强度升序返回当前模型实际支持的不重复档位，供 UI 精确渲染而不显示无效假档位。 */
    val distinctSupportedEfforts: List<ReasoningEffortValue>
        get() = qualityLevelToReasoningEffort.distinct()

    /** 将真实档位映射回兼容既有 1..5 持久化的规范档位值。 */
    fun canonicalQualityLevelFor(effort: ReasoningEffortValue): Int {
        val index = qualityLevelToReasoningEffort.indexOf(effort)
        return if (index >= 0) index + 1 else UserExecutionIntent.MIN_QUALITY_LEVEL
    }

    /** 根据思考档位给出合理的流式读取空闲超时，避免 xhigh/max 长静默推理提前 ReadTimeout。 */
    fun readTimeoutSecondsFor(enableThinking: Boolean, qualityLevel: Int): Long {
        if (!enableThinking || !supportsReasoning) return 180L
        val level = qualityLevel.coerceIn(
            UserExecutionIntent.MIN_QUALITY_LEVEL,
            UserExecutionIntent.MAX_QUALITY_LEVEL,
        )
        return when (reasoningEffortForQualityLevel(level)) {
            ReasoningEffortValue.XHIGH,
            ReasoningEffortValue.MAX -> 360L
            ReasoningEffortValue.HIGH -> 240L
            else -> 180L
        }
    }
}

data class UserExecutionIntent(
    val enableThinking: Boolean,
    val thinkingQualityLevel: Int,
) {
    init {
        require(thinkingQualityLevel in MIN_QUALITY_LEVEL..MAX_QUALITY_LEVEL) {
            "thinkingQualityLevel must be in $MIN_QUALITY_LEVEL..$MAX_QUALITY_LEVEL"
        }
    }

    companion object {
        const val MIN_QUALITY_LEVEL = 1
        const val MAX_QUALITY_LEVEL = 5
    }
}

data class CompiledModelRequest(
    val profile: ModelCapabilityProfile,
    val reasoningEffort: ReasoningEffortValue?,
    val reasoningSummaryEnabled: Boolean,
    val encryptedReasoningContentEnabled: Boolean,
    val background: Boolean,
    val store: Boolean?,
    val promptCacheEnabled: Boolean,
    val promptCacheNamespace: String?,
    val strictToolSchemasWhenCompatible: Boolean,
    val toolSearchEnabled: Boolean,
)

object ModelCapabilityResolver {
    fun resolve(
        providerType: ApiProviderType,
        modelName: String,
        apiEndpoint: String,
        providerIdentityType: ApiProviderType = providerType,
        accessProfile: AccessProfile = AccessProfile.STANDARD,
    ): ModelCapabilityProfile {
        if (providerType == ApiProviderType.OPENAI_RESPONSES || providerType == ApiProviderType.OPENAI_RESPONSES_GENERIC) {
            return resolveFromCore(
                protocol = ReasoningWireFormat.RESPONSES,
                provider = providerType,
                model = modelName,
                endpoint = apiEndpoint,
                identity = providerIdentityType,
                accessProfile = accessProfile,
            )
        }
        if (providerType == ApiProviderType.OPENAI ||
            providerType == ApiProviderType.OPENAI_GENERIC ||
            providerType == ApiProviderType.DEEPSEEK
        ) {
            return resolveFromCore(
                protocol = ReasoningWireFormat.CHAT_COMPLETIONS,
                provider = providerType,
                model = modelName,
                endpoint = apiEndpoint,
                identity = providerIdentityType,
            )
        }
        val normalizedModel = modelName.trim().lowercase()
        return ModelCapabilityProfile(
            profileId = "provider-baseline-v1",
            modelFamily = normalizedModel.ifBlank { providerType.name.lowercase() },
            providerContractAuthority = ProviderContractAuthority.NOT_APPLICABLE,
            reasoningWireFormat = ReasoningWireFormat.NONE,
            supportedReasoningEfforts = emptySet(),
            reasoningSummary = ReasoningSummaryCapability.NONE,
            reasoningReplay = ReasoningReplayCapability.NONE,
            executionPersistence = ExecutionPersistenceCapability.NONE,
            promptCache = PromptCacheCapability.NONE,
            promptCacheNamespace = null,
            toolSchema = ToolSchemaCapability.BASELINE,
            toolDiscovery = ToolDiscoveryCapability.EAGER_ONLY,
        )
    }

    private data class ProfileCacheKey(
        val protocol: ReasoningWireFormat,
        val provider: ApiProviderType,
        val model: String,
        val endpoint: String,
        val identity: ApiProviderType,
        val accessProfile: AccessProfile = AccessProfile.STANDARD,
    )

    private val profileCache =
        java.util.concurrent.ConcurrentHashMap<ProfileCacheKey, ModelCapabilityProfile>()

    /** 仅解码共享 Rust 核心的能力快照；Chat 与 Responses 共用同一模型匹配与端点权威规则。 */
    private fun resolveFromCore(
        protocol: ReasoningWireFormat,
        provider: ApiProviderType,
        model: String,
        endpoint: String,
        identity: ApiProviderType,
        accessProfile: AccessProfile = AccessProfile.STANDARD,
    ): ModelCapabilityProfile {
        val cacheKey = ProfileCacheKey(protocol, provider, model, endpoint, identity, accessProfile)
        profileCache[cacheKey]?.let { return it }
        val isOpenAiContract =
            provider == ApiProviderType.OPENAI || provider == ApiProviderType.OPENAI_RESPONSES
        val isDeepSeekIdentity =
            identity == ApiProviderType.DEEPSEEK || provider == ApiProviderType.DEEPSEEK
        val input = JSONObject()
            .put("protocol", if (protocol == ReasoningWireFormat.RESPONSES) "responses" else "chat")
            .put("providerContract", if (isOpenAiContract) "openai" else "compatible")
            .put("deepseekIdentity", isDeepSeekIdentity)
            .put("model", model)
            .put("endpoint", endpoint)
        val snapshot = JSONObject(KiyoriResponsesCore.resolveModelProfile(input.toString()))
        val values = snapshot.getJSONArray("mapping")
        val mapping = (0 until values.length()).map { index ->
            val wire = values.getString(index)
            ReasoningEffortValue.entries.first { it.wireValue == wire }
        }
        val namespace = if (snapshot.isNull("namespace")) null else snapshot.getString("namespace")
        val isResponses = protocol == ReasoningWireFormat.RESPONSES
        val isChatGptPlan = accessProfile == AccessProfile.CHATGPT_PLAN
        val resolved = ModelCapabilityProfile(
            profileId = if (isChatGptPlan) "${snapshot.getString("profile_id")}-chatgpt-plan" else snapshot.getString("profile_id"),
            modelFamily = snapshot.getString("model_family"),
            providerContractAuthority =
                when {
                    provider == ApiProviderType.DEEPSEEK -> ProviderContractAuthority.NOT_APPLICABLE
                    snapshot.getBoolean("official") -> ProviderContractAuthority.OPENAI_OFFICIAL
                    else -> ProviderContractAuthority.OPENAI_COMPATIBLE
                },
            reasoningWireFormat = protocol,
            supportedReasoningEfforts = mapping.toSet(),
            qualityLevelToReasoningEffort = mapping,
            supportsDisabledThinking = snapshot.getBoolean("disabled"),
            constrainedSampling = snapshot.optBoolean("constrained", false),
            reasoningSummary = if (snapshot.getBoolean("summary")) ReasoningSummaryCapability.OPENAI_AUTO else ReasoningSummaryCapability.NONE,
            reasoningReplay = if (snapshot.getBoolean("replay")) ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT else ReasoningReplayCapability.NONE,
            executionPersistence =
                when {
                    !isResponses -> ExecutionPersistenceCapability.NONE
                    isChatGptPlan -> ExecutionPersistenceCapability.RESPONSES_AT_MOST_ONCE
                    snapshot.getBoolean("background") -> ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME
                    else -> ExecutionPersistenceCapability.RESPONSES_AT_MOST_ONCE
                },
            promptCache = if (!isChatGptPlan && namespace != null) PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY else PromptCacheCapability.NONE,
            promptCacheNamespace = if (isChatGptPlan) null else namespace,
            toolSchema = if (snapshot.getBoolean("strict")) ToolSchemaCapability.STRICT_WHEN_SCHEMA_COMPATIBLE else ToolSchemaCapability.BASELINE,
            toolDiscovery = if (!isChatGptPlan && snapshot.getBoolean("search")) ToolDiscoveryCapability.OPENAI_TOOL_SEARCH else ToolDiscoveryCapability.EAGER_ONLY,
        )
        if (profileCache.size >= 256) {
            profileCache.clear()
        }
        profileCache[cacheKey] = resolved
        return resolved
    }
}

internal object OpenAiEndpointContract {
    fun resolve(
        providerType: ApiProviderType,
        apiEndpoint: String,
    ): ProviderContractAuthority =
        when (providerType) {
            ApiProviderType.OPENAI ->
                authorityForOfficialEndpoint(
                    providerType = providerType,
                    apiEndpoint = apiEndpoint,
                    expectedPath = "/v1/chat/completions",
                )

            ApiProviderType.OPENAI_RESPONSES ->
                authorityForOfficialEndpoint(
                    providerType = providerType,
                    apiEndpoint = apiEndpoint,
                    expectedPath = "/v1/responses",
                )

            ApiProviderType.OPENAI_GENERIC,
            ApiProviderType.OPENAI_RESPONSES_GENERIC,
            -> ProviderContractAuthority.OPENAI_COMPATIBLE

            else -> ProviderContractAuthority.NOT_APPLICABLE
        }

    private fun authorityForOfficialEndpoint(
        providerType: ApiProviderType,
        apiEndpoint: String,
        expectedPath: String,
    ): ProviderContractAuthority {
        val completedEndpoint =
            runCatching {
                EndpointCompleter.completeEndpoint(apiEndpoint, providerType)
            }.getOrNull()
                ?: return ProviderContractAuthority.OPENAI_COMPATIBLE
        val uri =
            runCatching { URI(completedEndpoint) }.getOrNull()
                ?: return ProviderContractAuthority.OPENAI_COMPATIBLE
        val port = if (uri.port == -1) 443 else uri.port
        val normalizedPath = uri.path.orEmpty().removeSuffix("/")
        val isOfficial =
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("api.openai.com", ignoreCase = true) &&
                port == 443 &&
                uri.userInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                normalizedPath.equals(expectedPath, ignoreCase = true)
        return if (isOfficial) {
            ProviderContractAuthority.OPENAI_OFFICIAL
        } else {
            ProviderContractAuthority.OPENAI_COMPATIBLE
        }
    }
}

object ModelRequestCompiler {
    fun compile(
        profile: ModelCapabilityProfile,
        intent: UserExecutionIntent,
    ): CompiledModelRequest {
        val reasoningEffort =
            when {
                profile.reasoningWireFormat == ReasoningWireFormat.NONE -> null
                profile.supportedReasoningEfforts.isEmpty() -> null
                !intent.enableThinking -> {
                    require(profile.supportsDisabledThinking) {
                        "${profile.modelFamily} 不支持关闭思考（none）；请开启思考并选择 low 至 max。"
                    }
                    ReasoningEffortValue.NONE
                }
                else -> {
                    profile.reasoningEffortForQualityLevel(intent.thinkingQualityLevel)
                }
            }
        val resumableBackground =
            profile.executionPersistence ==
                ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME
        val isChatGptPlan = profile.profileId.endsWith("-chatgpt-plan")
        val promptCacheEnabled =
            profile.promptCache == PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY

        return CompiledModelRequest(
            profile = profile,
            reasoningEffort = reasoningEffort,
            reasoningSummaryEnabled =
                intent.enableThinking &&
                    reasoningEffort != null &&
                    profile.reasoningSummary == ReasoningSummaryCapability.OPENAI_AUTO,
            encryptedReasoningContentEnabled =
                intent.enableThinking &&
                    reasoningEffort != null &&
                    reasoningEffort != ReasoningEffortValue.NONE &&
                    profile.reasoningReplay ==
                        ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT,
            background = resumableBackground,
            store = false.takeIf { resumableBackground || isChatGptPlan },
            promptCacheEnabled = promptCacheEnabled,
            promptCacheNamespace = profile.promptCacheNamespace,
            strictToolSchemasWhenCompatible =
                profile.toolSchema == ToolSchemaCapability.STRICT_WHEN_SCHEMA_COMPATIBLE,
            toolSearchEnabled =
                profile.toolDiscovery == ToolDiscoveryCapability.OPENAI_TOOL_SEARCH,
        )
    }

}

/** 三种 DeepSeek 协议共用用户档位，协议适配器只负责字段形状。 */
internal object DeepSeekReasoningPolicy {
    val qualityMapping = listOf(
        ReasoningEffortValue.LOW, ReasoningEffortValue.HIGH, ReasoningEffortValue.MAX,
        ReasoningEffortValue.MAX, ReasoningEffortValue.MAX,
    )

    fun effort(level: Int): String {
        require(level in 1..5) { "thinkingQualityLevel must be in 1..5" }
        return qualityMapping[level - 1].wireValue
    }
}
