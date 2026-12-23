package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.EngineId
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import java.security.MessageDigest

enum class ToolCapabilityAvailability {
    AVAILABLE,
    NEEDS_CONFIG,
    DISABLED_BY_USER,
    FORBIDDEN_BY_POLICY,
    UNSUPPORTED_BY_ENGINE,
    UNAVAILABLE_RUNTIME,
}

enum class ToolRiskClass {
    READ_ONLY,
    WORKSPACE_MUTATION,
    TERMINAL_EXEC,
    EXTERNAL_NETWORK,
    PAID_GENERATION,
    EXTENSION_CALL,
}

data class EngineToolDescriptor(
    val toolId: String,
    val groupId: String,
    val sourceId: String,
    val schemaVersion: Int,
    val riskClass: ToolRiskClass,
    val isBilled: Boolean,
    val availability: ToolCapabilityAvailability,
    val reason: String? = null,
    val displayTitle: String = toolId,
)

data class HostProviderDiagnostic(
    val providerId: String,
    val toolName: String,
    val displayName: String,
    val packagedInAssets: Boolean,
    val userEnabled: Boolean,
    val envConfigured: Boolean,
    val missingEnvVars: List<String>,
    val forbiddenByPolicy: Boolean,
    val callable: Boolean,
    val diagnosticCode: String,
    val diagnosticMessage: String,
)

data class EngineToolCatalogSnapshot(
    val engineId: EngineId,
    val effectiveGroups: Set<String>,
    val visibleTools: List<EngineToolDescriptor>,
    val declarationFingerprint: String,
    val webSearchRoute: String, // "official_live" | "official_cached" | "host_extension" | "disabled"
    val resolvedWebSearchProvider: HostProviderDiagnostic? = null,
    val resolvedImageProvider: HostProviderDiagnostic? = null,
) {
    val visibleToolIds: Set<String>
        get() = visibleTools.filter { it.availability == ToolCapabilityAvailability.AVAILABLE }.map { it.toolId }.toSet()

    fun isGroupEnabled(groupId: String): Boolean = groupId in effectiveGroups
}

/**
 * Single authoritative intersection of engine capability, user explicit selection,
 * permission preset, policy overrides, character restrictions, and host provider readiness.
 *
 * UI, developer instructions, dynamic tool declarations, slash commands, and runtime dispatch
 * MUST consume this exact view rather than computing parallel visibility rules.
 */
object EngineToolCatalog {
    const val GROUP_FILES = "files"
    const val GROUP_TERMINAL = "terminal"
    const val GROUP_PLAN = "plan"
    const val GROUP_MEMORY = "memory"
    const val GROUP_WEB_SEARCH = "web_search"
    const val GROUP_WEB_OPEN = "web_open"
    const val GROUP_WEB_LEGACY = "web"
    const val GROUP_IMAGE = "image"
    const val GROUP_EXTENSIONS = "extensions"

    /** Tools that can never be invoked recursively through generic extension dispatch. */
    private val RECURSIVE_OR_BLOCKED_EXTENSIONS = setOf(
        "search", "proxy", "tool_search", "use_package", "package_proxy",
        "execute_sandbox_script_direct",
        "kiyori_list_extensions",
        "kiyori_call_extension",
        "kiyori_image",
        "kiyori_web_search",
        "kiyori_visit_web",
        "kiyori_terminal_exec",
        "kiyori_fs_write",
        "kiyori_fs_write_begin",
        "kiyori_fs_write_chunk",
        "kiyori_fs_write_commit",
        "kiyori_fs_write_abort",
        "kiyori_fs_edit",
        "kiyori_fs_delete",
        "kiyori_artifact_list",
        "kiyori_artifact_stat",
        "kiyori_artifact_view",
        "kiyori_artifact_export",
    )

    /**
     * Normalizes legacy `"web"` group into separated `"web_search"` and `"web_open"` permissions,
     * while strictly respecting an explicit empty set (never re-enabling defaults).
     */
    fun normalizeRequestedGroups(
        rawGroups: Set<String>,
        officialWebSearchMode: String,
        imageSourceMode: CodexImageSourceMode,
        hasExplicitImageProvider: Boolean,
        hasExplicitWebSearchProvider: Boolean,
    ): Set<String> {
        val out = LinkedHashSet<String>()
        for (raw in rawGroups) {
            when (raw.trim().lowercase()) {
                GROUP_FILES -> out += GROUP_FILES
                GROUP_TERMINAL -> out += GROUP_TERMINAL
                GROUP_PLAN -> out += GROUP_PLAN
                GROUP_MEMORY -> out += GROUP_MEMORY
                GROUP_EXTENSIONS -> out += GROUP_EXTENSIONS
                GROUP_WEB_OPEN -> out += GROUP_WEB_OPEN
                GROUP_WEB_SEARCH -> out += GROUP_WEB_SEARCH
                GROUP_WEB_LEGACY -> {
                    out += GROUP_WEB_OPEN
                    if (officialWebSearchMode == "disabled" && hasExplicitWebSearchProvider) {
                        out += GROUP_WEB_SEARCH
                    }
                }
                GROUP_IMAGE -> out += GROUP_IMAGE
            }
        }
        // Never allow both official Codex web search and host keyword search in the same turn.
        if (officialWebSearchMode != "disabled") {
            out -= GROUP_WEB_SEARCH
        } else if (GROUP_WEB_SEARCH in out && !hasExplicitWebSearchProvider) {
            out -= GROUP_WEB_SEARCH
        }
        // Image tool is only declared when an explicit verifiable host/API image provider is configured.
        val imageAllowed = when (imageSourceMode) {
            CodexImageSourceMode.KIYORI_EXTENSION,
            CodexImageSourceMode.OPENAI_API -> hasExplicitImageProvider
            CodexImageSourceMode.CODEX_OFFICIAL,
            CodexImageSourceMode.LOCAL_NIGHTMARE,
            CodexImageSourceMode.DISABLED -> false
        }
        if (!imageAllowed) out -= GROUP_IMAGE
        return out
    }

    /**
     * Builds the deterministic, pure capability intersection snapshot for a turn.
     */
    fun resolveSnapshot(
        engineId: EngineId,
        modelSupportsTools: Boolean,
        requestedGroups: Set<String>,
        permissionPreset: CodexPermissionPreset,
        officialWebSearchMode: String,
        imageSourceMode: CodexImageSourceMode,
        webSearchProvider: HostProviderDiagnostic? = null,
        imageProvider: HostProviderDiagnostic? = null,
        hasExplicitOpenAiImageConfig: Boolean = false,
        forbiddenTools: Set<String> = emptySet(),
        characterForbiddenTools: Set<String> = emptySet(),
        supportsReverseHostTools: Boolean = engineId == EngineId.CODEX,
        hasValidSelectionGrant: Boolean = true,
    ): EngineToolCatalogSnapshot {
        val allForbidden = (forbiddenTools + characterForbiddenTools).map { it.lowercase() }.toSet()
        val hasExplicitImage = when (imageSourceMode) {
            CodexImageSourceMode.KIYORI_EXTENSION -> imageProvider?.callable == true
            CodexImageSourceMode.OPENAI_API -> hasExplicitOpenAiImageConfig
            else -> false
        }
        val hasExplicitWebSearch = webSearchProvider?.callable == true

        val normalizedGroups = if (!modelSupportsTools || !supportsReverseHostTools) {
            emptySet()
        } else {
            normalizeRequestedGroups(
                rawGroups = requestedGroups,
                officialWebSearchMode = officialWebSearchMode,
                imageSourceMode = imageSourceMode,
                hasExplicitImageProvider = hasExplicitImage,
                hasExplicitWebSearchProvider = hasExplicitWebSearch,
            )
        }

        val descriptors = mutableListOf<EngineToolDescriptor>()
        for (spec in CodexDynamicTools.allSpecs()) {
            val toolId = spec.name
            val group = spec.group
            val isMutating = spec.isMutating
            val riskClass = resolveRiskClass(toolId, group, imageSourceMode)
            val isBilled = toolId == "kiyori_image" && imageSourceMode == CodexImageSourceMode.OPENAI_API

            val (availability, reason) = when {
                !supportsReverseHostTools ->
                    ToolCapabilityAvailability.UNSUPPORTED_BY_ENGINE to "当前引擎不支持反向调用 Kiyori 宿主工具"
                !modelSupportsTools ->
                    ToolCapabilityAvailability.UNSUPPORTED_BY_ENGINE to "当前模型不支持工具调用"
                toolId.lowercase() in allForbidden ->
                    ToolCapabilityAvailability.FORBIDDEN_BY_POLICY to "已被工具权限策略或角色卡禁用"
                group !in normalizedGroups -> {
                    val detail = when {
                        group == GROUP_IMAGE && imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL ->
                            "当前 ChatGPT 套餐通道不含原生绘图，请在「扩展 → 插件 → Codex引擎连接」选择绘图服务"
                        group == GROUP_IMAGE && imageSourceMode == CodexImageSourceMode.LOCAL_NIGHTMARE ->
                            "旧绘图配置需明确指定绘图扩展提供方"
                        group == GROUP_IMAGE && imageSourceMode == CodexImageSourceMode.KIYORI_EXTENSION ->
                            imageProvider?.diagnosticMessage ?: "未选择可用的绘图扩展提供方"
                        group == GROUP_IMAGE && imageSourceMode == CodexImageSourceMode.OPENAI_API ->
                            "未选择有效的官方 OpenAI 单密钥生图配置"
                        group == GROUP_WEB_SEARCH && officialWebSearchMode != "disabled" ->
                            "本轮已启用 Codex 官方联网搜索，不重复暴露宿主搜索"
                        group == GROUP_WEB_SEARCH ->
                            webSearchProvider?.diagnosticMessage ?: "未选择可用的 Kiyori 联网搜索扩展"
                        else -> "未对当前引擎开放该能力分组"
                    }
                    ToolCapabilityAvailability.DISABLED_BY_USER to detail
                }
                toolId in com.kiyori.runtime.engines.tools.EngineToolBroker.ALLOWED_TOOLS && !hasValidSelectionGrant ->
                    ToolCapabilityAvailability.DISABLED_BY_USER to "当前对话未绑定选区文件授权"
                permissionPreset == CodexPermissionPreset.READ_ONLY && isMutating ->
                    ToolCapabilityAvailability.FORBIDDEN_BY_POLICY to "当前对话为只读模式，禁止写入、执行或持久化变更"
                else -> ToolCapabilityAvailability.AVAILABLE to null
            }

            descriptors += EngineToolDescriptor(
                toolId = toolId,
                groupId = group,
                sourceId = when (toolId) {
                    "kiyori_image" -> when (imageSourceMode) {
                        CodexImageSourceMode.OPENAI_API -> "openai_api"
                        CodexImageSourceMode.KIYORI_EXTENSION -> imageProvider?.providerId ?: "kiyori_extension"
                        else -> "none"
                    }
                    "kiyori_web_search" -> webSearchProvider?.providerId ?: "none"
                    else -> "kiyori_host:$group"
                },
                schemaVersion = CodexDynamicTools.SCHEMA_VERSION,
                riskClass = riskClass,
                isBilled = isBilled,
                availability = availability,
                reason = reason,
                displayTitle = spec.displayTitle,
            )
        }

        val effectiveGroups = descriptors
            .filter { it.availability == ToolCapabilityAvailability.AVAILABLE }
            .map { it.groupId }
            .toSet()

        val fingerprint = computeDeclarationFingerprint(
            descriptors.filter { it.availability == ToolCapabilityAvailability.AVAILABLE },
        )

        val webSearchRoute = when {
            officialWebSearchMode == "live" -> "official_live"
            officialWebSearchMode == "cached" -> "official_cached"
            GROUP_WEB_SEARCH in effectiveGroups -> "host_extension"
            else -> "disabled"
        }

        return EngineToolCatalogSnapshot(
            engineId = engineId,
            effectiveGroups = effectiveGroups,
            visibleTools = descriptors,
            declarationFingerprint = fingerprint,
            webSearchRoute = webSearchRoute,
            resolvedWebSearchProvider = webSearchProvider,
            resolvedImageProvider = imageProvider,
        )
    }

    /**
     * Checks whether an existing Codex thread (which cannot update `dynamicTools` on `thread/resume`)
     * has newly requested capabilities that were NOT present when the thread started.
     * Shrinking permissions is always allowed in-place (enforced immediately at host runtime).
     */
    fun requiresNewBranchForTools(
        previousDeclaredToolIds: Set<String>?,
        nextVisibleToolIds: Set<String>,
    ): Boolean {
        if (previousDeclaredToolIds == null) return false
        return nextVisibleToolIds.any { it !in previousDeclaredToolIds }
    }

    /**
     * S12 / §6.1: Shared single classifier deciding whether a `PackageTool` is documentation-only
     * (`advice == true`). Used identically by registration (`PackageManager`), discovery
     * (`ConversationTools.collectExecutableExtensions`), schema lookup, and invocation guard so
     * advice entries NEVER appear as executable tools and NEVER trigger activation or approval.
     */
    fun isDocumentationOnlyAdvice(isAdvice: Boolean): Boolean = isAdvice

    /**
     * Filters generic extension tools so disabled/forbidden/recursive/mutating-in-read-only tools
     * are NEVER exposed by `kiyori_list_extensions` or executable via `kiyori_call_extension`.
     */
    fun filterVisibleExtensionNames(
        allToolNames: Collection<String>,
        permissionPreset: CodexPermissionPreset,
        forbiddenTools: Set<String>,
        characterAllowedTools: Set<String>? = null,
        enabledGroups: Set<String>,
        adviceToolNames: Set<String> = emptySet(),
    ): List<String> {
        if (GROUP_EXTENSIONS !in enabledGroups) return emptyList()
        val forbiddenLower = forbiddenTools.map { it.lowercase() }.toSet()
        val adviceLower = adviceToolNames.map { it.lowercase() }.toSet()
        val allowedLower = characterAllowedTools?.map { it.lowercase() }?.toSet()
        return allToolNames
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { name ->
                val lower = name.lowercase()
                if (lower in adviceLower) return@filter false
                if (lower in RECURSIVE_OR_BLOCKED_EXTENSIONS) return@filter false
                if (lower in forbiddenLower) return@filter false
                if (allowedLower != null && lower !in allowedLower &&
                    name.substringBefore(':').lowercase() !in allowedLower
                ) {
                    return@filter false
                }
                // Block tools whose dedicated capability group owns provider selection and billing.
                // Explicit user-enabled third-party search scripts (e.g. tavily_search, zhipu_search,
                // serpapi_search, brave_search:web_search, duckduckgo_search) remain discoverable
                // when the user enables both the script package and the `extensions` group.
                val pkgPrefix = name.substringBefore(':', missingDelimiterValue = "").lowercase()
                if (lower.contains("draw_image") || lower.contains("image_gen") ||
                    lower == "web_search" || lower == "search_web" ||
                    pkgPrefix == "openai_web_search" || pkgPrefix == "deepseek_web_search" ||
                    (pkgPrefix == "various_search" && lower.endsWith(":search_web"))
                ) return@filter false
                if (GROUP_WEB_OPEN !in enabledGroups && lower == "visit_web") {
                    return@filter false
                }
                if (GROUP_TERMINAL !in enabledGroups && lower.contains("terminal")) {
                    return@filter false
                }
                if (permissionPreset == CodexPermissionPreset.READ_ONLY && isLikelyMutatingExtension(lower)) {
                    return@filter false
                }
                true
            }
            .distinct()
            .sorted()
            .toList()
    }

    fun isLikelyMutatingExtension(toolNameLower: String): Boolean {
        val mutatingKeywords = listOf(
            "write", "edit", "delete", "remove", "create", "apply", "patch",
            "exec", "run", "shell", "terminal", "install", "uninstall",
            "send", "post", "publish", "save", "update", "modify", "draw", "generate",
            "click", "tap", "swipe", "input", "act", "screen_control",
        )
        return mutatingKeywords.any { toolNameLower.contains(it) }
    }

    fun computeDeclarationFingerprint(activeTools: List<EngineToolDescriptor>): String {
        val payload = activeTools
            .sortedBy { it.toolId }
            .joinToString("|") { "${it.toolId}@v${it.schemaVersion}:${it.sourceId}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun resolveRiskClass(
        toolId: String,
        group: String,
        imageSourceMode: CodexImageSourceMode,
    ): ToolRiskClass = when {
        toolId == "kiyori_image" && imageSourceMode == CodexImageSourceMode.OPENAI_API -> ToolRiskClass.PAID_GENERATION
        toolId == "kiyori_image" -> ToolRiskClass.WORKSPACE_MUTATION
        group == GROUP_TERMINAL -> ToolRiskClass.TERMINAL_EXEC
        group == GROUP_WEB_SEARCH || group == GROUP_WEB_OPEN -> ToolRiskClass.EXTERNAL_NETWORK
        group == GROUP_EXTENSIONS -> ToolRiskClass.EXTENSION_CALL
        toolId in setOf(
            "kiyori_fs_edit",
            "kiyori_fs_write",
            "kiyori_fs_write_begin",
            "kiyori_fs_write_chunk",
            "kiyori_fs_write_commit",
            "kiyori_fs_write_abort",
            "kiyori_fs_delete",
            "kiyori_artifact_export",
            "kiyori_propose_patch",
            "kiyori_memory_save",
            "kiyori_plan_update",
        ) -> ToolRiskClass.WORKSPACE_MUTATION
        else -> ToolRiskClass.READ_ONLY
    }
}
