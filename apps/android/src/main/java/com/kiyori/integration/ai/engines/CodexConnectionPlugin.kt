package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import com.kiyori.runtime.extensions.toolpkg.PackageManager

/** Native connector. No script package, API key storage or second tool registry. */
internal object CodexConnectionPlugin : OperitPlugin {
    override val id = "builtin.native.codex_connection"
    override fun register() = Unit // Tools are scoped to admitted Codex turns, never global prompts.

    val entry = PackageManager.ToolPkgContainerDetails(
        packageName = id,
        displayName = "Codex 工具连接",
        description = "内置插件 · 向 Codex 开放文件、终端、任务计划等 Kiyori 宿主工具桥接",
        category = "ai",
        version = "0.1.0",
        author = listOf("Kiyori"),
        resourceCount = 0, wasmModuleCount = 0, workflowTemplateCount = 0,
        workspaceTemplateCount = 0, uiModuleCount = 0, wasmModules = emptyList(),
        toolboxUiModules = emptyList(), subpackages = emptyList(),
        workflowTemplates = emptyList(), workspaceTemplates = emptyList(),
    )

    fun expanded(groups: Set<String>): Set<String> =
        if ("web" in groups) groups - "web" + "web_open" + "web_search" else groups

    fun groups(
        preset: DefaultEnginePreference,
        choice: DefaultEnginePreference?,
        bound: Boolean,
    ): Set<String> {
        if (!preset.connectionEnabled) return emptySet()
        val configured = expanded(preset.tools)
        // thread/resume cannot add new dynamic declarations. Revocations take effect immediately.
        if (choice == null) return if (bound) emptySet() else configured
        if (choice.tools.isEmpty()) return emptySet()
        return if (bound || choice.parentChatId != null || choice.toolsExplicitlyConfigured) {
            configured.intersect(expanded(choice.tools))
        } else configured
    }

    /**
     * Native Codex image generation is decoupled from host tool bridge (`connectionEnabled` /
     * host `image` group). It depends solely on explicit managed login match, vision capability,
     * non-READ_ONLY permission preset, and explicit `CODEX_OFFICIAL` selection.
     */
    fun nativeImages(
        preset: DefaultEnginePreference,
        loginId: String?,
        permission: CodexPermissionPreset,
        vision: Boolean,
    ): Boolean = loginId != null && loginId == preset.managedLoginId && vision &&
        permission != CodexPermissionPreset.READ_ONLY &&
        preset.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id

    fun accepts(preset: DefaultEnginePreference, plan: TurnPlan, name: String): Boolean {
        if (!preset.connectionEnabled || plan.allowedToolIds?.contains(name) == false) return false
        val spec = CodexDynamicTools.specOf(name) ?: return false
        if (spec.group !in expanded(preset.tools) || spec.group !in plan.enabledTools) return false
        return when (name) {
            "kiyori_web_search" -> preset.webSearch == "disabled" && preset.webSearchProviderId == plan.webSearchProviderId
            "kiyori_image" -> preset.imageSourceMode == plan.imageSourceMode.id &&
                preset.imageConfigId == plan.imageConfigId && preset.imageProviderId == plan.imageProviderId
            else -> true
        }
    }
}
