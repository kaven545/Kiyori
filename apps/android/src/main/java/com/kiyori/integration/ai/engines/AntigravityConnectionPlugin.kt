package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.extensions.plugins.OperitPlugin

internal object AntigravityConnectionPlugin : OperitPlugin {
    override val id = "builtin.native.antigravity_connection"
    override fun register() = Unit

    val entry = CodexConnectionPlugin.entry.copy(
        packageName = id,
        displayName = "Antigravity 工具连接",
        description = "内置插件 · 管理 Antigravity 可调用的 Kiyori 工作区、终端、计划和扩展",
    )
    val groups = setOf("files", "terminal", "plan", "memory", "web_open", "extensions")

    fun forAccount(
        pref: DefaultEnginePreference,
        account: com.kiyori.integration.ai.accounts.AntigravityOverview,
    ): DefaultEnginePreference = if (account.hasValidSessionIdentity &&
        account.registrationId == pref.registrationId && account.grantEpoch == pref.grantEpoch
    ) pref else pref.copy(
        registrationId = account.registrationId, grantEpoch = account.grantEpoch, connectionEnabled = false,
        tools = setOf("plan"), modelId = null, effortId = null, permissionPreset = "ask",
    )

    fun enabled(preset: DefaultEnginePreference, funding: FundingRef.HostAccount): Set<String> =
        if (preset.connectionEnabled && preset.engineId == EngineId.ANTIGRAVITY.value &&
            funding.runtime == RuntimeId.ACP_ANTIGRAVITY &&
            preset.registrationId == funding.registration.value && preset.grantEpoch == funding.grantEpoch
        ) preset.tools.intersect(groups) else emptySet()

    fun accepts(preset: DefaultEnginePreference, plan: TurnPlan, name: String): Boolean {
        val source = plan.funding as? FundingRef.HostAccount ?: return false
        val group = CodexDynamicTools.groupOf(name) ?: return false
        return plan.engine == EngineId.ANTIGRAVITY && plan.allowedToolIds?.contains(name) == true &&
            group in plan.enabledTools && group in enabled(preset, source)
    }
}
