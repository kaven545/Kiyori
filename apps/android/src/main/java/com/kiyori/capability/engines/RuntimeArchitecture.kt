package com.kiyori.capability.engines

import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.CompanionRuntimeProbeResult

/**
 * Five-axis multi-runtime architecture foundation separating:
 * 1. Engine ([EngineId])
 * 2. Runtime execution location ([RuntimeLocation]) & live instance ([RuntimeInstance])
 * 3. Model provider & account/billing identity
 * 4. Host execution environment & permissions
 * 5. Dynamic declared capabilities ([UnifiedAgentCapabilities])
 *
 * Also serves as the SINGLE authoritative status projector ([RuntimeStatusProjection])
 * shared by EngineManagementPage, CodexSettingsPage, DshRuntimePage, and the chat bottom drawer
 * so different UI surfaces can never disagree on runtime readiness.
 */

sealed interface RuntimeLocation {
    data object BuiltIn : RuntimeLocation
    data class Companion(val packageName: String) : RuntimeLocation
    data class ExternalLocal(val connectionId: String) : RuntimeLocation
    data class Remote(val hostId: String) : RuntimeLocation
}

enum class RuntimeLifecycleState {
    NOT_INSTALLED,
    INSTALLING,
    STARTING,
    CHECKING,
    LOGIN_REQUIRED,
    PROTOCOL_UNVERIFIED,
    READY,
    RUNNING,
    ERROR,
    PREVIEW_ONLY,
}

enum class RuntimeStatusTone {
    NEUTRAL,
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

data class RuntimeInstance(
    val instanceId: String,
    val engineId: EngineId,
    val location: RuntimeLocation,
    val displayName: String,
    val version: String? = null,
    val lifecycleState: RuntimeLifecycleState,
    val statusSummary: String,
    val detailReason: String? = null,
    val tone: RuntimeStatusTone,
    val canStartConversation: Boolean,
    val primaryActionLabel: String? = null,
)

data class UnifiedAgentCapabilities(
    val streaming: Boolean = true,
    val images: Boolean = false,
    val attachments: Boolean = false,
    val reasoning: Boolean = false,
    val reasoningLevels: List<String> = emptyList(),
    val webSearch: Boolean = false,
    val imageGeneration: Boolean = false,
    val toolCalling: Boolean = false,
    val mcp: Boolean = false,
    val skills: Boolean = false,
    val plugins: Boolean = false,
    val sessionResume: Boolean = false,
    val sessionFork: Boolean = false,
    val sessionCompaction: Boolean = false,
    val approvals: Boolean = false,
    val steer: Boolean = false,
    val queue: Boolean = false,
    val workspace: Boolean = false,
    val usageReporting: Boolean = false,
    val provenance: String = "unverified",
)

/**
 * Stable logical file address shared across Android, Ubuntu PRoot, Companion APKs, and Remote hosts:
 * `kiyori://workspace/<rootKey>/<relativePath>`
 */
data class WorkspaceFileId(
    val rootKey: String,
    val relativePath: String,
) {
    fun toLogicalUri(): String {
        val cleanRel = relativePath.trimStart('/')
        return if (cleanRel.isEmpty()) {
            "$SCHEME://$AUTHORITY/$rootKey"
        } else {
            "$SCHEME://$AUTHORITY/$rootKey/$cleanRel"
        }
    }

    companion object {
        const val SCHEME = "kiyori"
        const val AUTHORITY = "workspace"
        private const val PREFIX = "$SCHEME://$AUTHORITY/"

        fun parseLogicalUri(raw: String): WorkspaceFileId? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(PREFIX)) return null
            val body = trimmed.removePrefix(PREFIX)
            val slash = body.indexOf('/')
            val rootKey = (if (slash < 0) body else body.substring(0, slash)).trim()
            if (rootKey.isEmpty() || rootKey.contains("..")) return null
            val rel = if (slash < 0) "" else body.substring(slash + 1)
            val validated = WorkspacePathValidator.validateRelativePath(rel, allowRootSelf = true)
            val normalizedRel = (validated as? PathValidationResult.Valid)?.relativePath ?: return null
            return WorkspaceFileId(rootKey = rootKey, relativePath = normalizedRel)
        }

        /**
         * Decodes `<rootKey>:<relativePath>` prefix emitted by multi-root tool outputs
         * (fixes Codex实测 issue where tools emitted `root_0:dir/file` but input parser rejected it).
         */
        fun parseRootPrefixedPath(raw: String, knownRootKeys: Set<String>): WorkspaceFileId? {
            val trimmed = raw.trim()
            val colon = trimmed.indexOf(':')
            if (colon <= 0) return null
            val prefix = trimmed.substring(0, colon)
            if (prefix !in knownRootKeys) return null
            val rel = trimmed.substring(colon + 1)
            val validated = WorkspacePathValidator.validateRelativePath(rel, allowRootSelf = true)
            val normalizedRel = (validated as? PathValidationResult.Valid)?.relativePath ?: return null
            return WorkspaceFileId(rootKey = prefix, relativePath = normalizedRel)
        }
    }
}

/**
 * Single authoritative status projection shared across all runtime directory, detail, and chat surfaces.
 */
object RuntimeStatusProjection {

    fun projectKiyori(configCount: Int): RuntimeInstance = RuntimeInstance(
        instanceId = "kiyori:builtin",
        engineId = EngineId.KIYORI,
        location = RuntimeLocation.BuiltIn,
        displayName = "Kiyori",
        version = "0.1.0",
        lifecycleState = RuntimeLifecycleState.READY,
        statusSummary = if (configCount > 0) "内置 · 默认 · $configCount 项模型配置" else "内置 · 默认 · API 与本地模型",
        tone = RuntimeStatusTone.INFO,
        canStartConversation = true,
        primaryActionLabel = "管理",
    )

    fun projectCodex(
        checking: Boolean,
        probe: CompanionRuntimeProbeResult,
        hasOfficialLogin: Boolean,
        hasLegacyPlanOnly: Boolean,
        activeWorkspaceLabel: String? = null,
    ): RuntimeInstance {
        val location = RuntimeLocation.Companion("com.kiyori.codexruntime")
        val state: RuntimeLifecycleState
        val summary: String
        val detail: String?
        val tone: RuntimeStatusTone
        val action: String

        when {
            checking -> {
                state = RuntimeLifecycleState.CHECKING
                summary = "检查配套组件中"
                detail = null
                tone = RuntimeStatusTone.WARNING
                action = "查看"
            }
            probe.state == RuntimeInstallState.NOT_INSTALLED || probe.state == RuntimeInstallState.BINARY_NOT_BUNDLED -> {
                state = RuntimeLifecycleState.NOT_INSTALLED
                summary = "尚未安装配套组件"
                detail = "使用 Codex 需要安装独立配套 APK，安装后自动完成发现与握手。"
                tone = RuntimeStatusTone.WARNING
                action = "查看安装"
            }
            probe.issue != null || probe.state == RuntimeInstallState.INCOMPATIBLE_VERSION -> {
                state = RuntimeLifecycleState.ERROR
                summary = "组件签名或版本异常"
                detail = "请检查配套组件安装来源、签名一致性与协议版本。"
                tone = RuntimeStatusTone.ERROR
                action = "诊断"
            }
            probe.state != RuntimeInstallState.READY -> {
                state = RuntimeLifecycleState.CHECKING
                summary = "待运行启动自检"
                detail = "需完成配套组件握手与能力校验。"
                tone = RuntimeStatusTone.WARNING
                action = "检测"
            }
            hasOfficialLogin -> {
                state = RuntimeLifecycleState.READY
                summary = if (!activeWorkspaceLabel.isNullOrBlank()) "已就绪 · $activeWorkspaceLabel" else "已就绪 · 官方登录"
                detail = null
                tone = RuntimeStatusTone.SUCCESS
                action = "管理"
            }
            hasLegacyPlanOnly -> {
                state = RuntimeLifecycleState.LOGIN_REQUIRED
                summary = "待完成 Codex 官方登录"
                detail = "旧套餐线程仍可兼容续聊；新对话请完成 Codex 官方设备码登录以获得完整能力。"
                tone = RuntimeStatusTone.WARNING
                action = "前往登录"
            }
            else -> {
                state = RuntimeLifecycleState.LOGIN_REQUIRED
                summary = "待登录 Codex 账号"
                detail = "组件已就绪，请前往「我的账号 → Codex」完成 Codex 官方登录。"
                tone = RuntimeStatusTone.WARNING
                action = "前往登录"
            }
        }

        return RuntimeInstance(
            instanceId = "codex:companion",
            engineId = EngineId.CODEX,
            location = location,
            displayName = "Codex",
            version = probe.cliVersion,
            lifecycleState = state,
            statusSummary = summary,
            detailReason = detail,
            tone = tone,
            canStartConversation = state == RuntimeLifecycleState.READY,
            primaryActionLabel = action,
        )
    }

    fun projectDsh(
        checking: Boolean,
        hostAvailable: Boolean,
        accountSignedIn: Boolean,
        probe: DshSessionCapabilityProbe?,
    ): RuntimeInstance {
        val location = RuntimeLocation.ExternalLocal("local_dsh_host")
        val paired = probe?.hostPaired ?: hostAvailable
        val signedIn = probe?.accountSignedIn ?: accountSignedIn
        val protocolVerified = probe != null && probe.sessionProtocolSupported && probe.sessionTransportVerified
        val modelCount = probe?.availableModels?.size ?: 0

        val state: RuntimeLifecycleState
        val summary: String
        val detail: String?
        val tone: RuntimeStatusTone
        val action: String

        when {
            checking -> {
                state = RuntimeLifecycleState.CHECKING
                summary = "正在检测本机 DSH 服务"
                detail = null
                tone = RuntimeStatusTone.INFO
                action = "检测中"
            }
            !paired -> {
                state = RuntimeLifecycleState.NOT_INSTALLED
                summary = "尚未连接本机运行时（实验）"
                detail = "独立运行时 APK 正在规划中；当前可通过高级入口连接已运行的本机 DSH 服务。"
                tone = RuntimeStatusTone.INFO
                action = "连接主机"
            }
            !signedIn -> {
                state = RuntimeLifecycleState.LOGIN_REQUIRED
                summary = "已连接本机服务 · 待登录 DeepSeek 账号"
                detail = "本机 DSH 服务已响应，但尚未完成 DeepSeek 账号登录。"
                tone = RuntimeStatusTone.WARNING
                action = "前往登录"
            }
            !protocolVerified -> {
                state = RuntimeLifecycleState.PROTOCOL_UNVERIFIED
                summary = "已连接 · 待验证会话协议（实验）"
                detail = "完成主机连接后仍需验证 /api/remote.mux 流式订阅、复合选模与断线恢复，当前不可发送对话。"
                tone = RuntimeStatusTone.WARNING
                action = "检查协议"
            }
            modelCount == 0 -> {
                state = RuntimeLifecycleState.PROTOCOL_UNVERIFIED
                summary = "已验证协议 · 暂无可用模型"
                detail = "未从本机 DSH 服务获取到模型目录，请刷新或检查账号状态。"
                tone = RuntimeStatusTone.WARNING
                action = "刷新模型"
            }
            else -> {
                state = RuntimeLifecycleState.READY
                summary = "已就绪 · $modelCount 个模型可用"
                detail = null
                tone = RuntimeStatusTone.SUCCESS
                action = "管理"
            }
        }

        return RuntimeInstance(
            instanceId = "dsh:local",
            engineId = EngineId.DEEPSEEK_HARNESS,
            location = location,
            displayName = "DeepSeek Harness",
            version = null,
            lifecycleState = state,
            statusSummary = summary,
            detailReason = detail,
            tone = tone,
            canStartConversation = state == RuntimeLifecycleState.READY,
            primaryActionLabel = action,
        )
    }

    fun projectAntigravity(
        checking: Boolean,
        componentIssue: String?,
        sessionServiceSupported: Boolean,
        signedIn: Boolean,
        catalogLoading: Boolean,
        modelCount: Int,
        catalogError: String? = null,
        cliVersion: String? = null,
    ): RuntimeInstance {
        val location = RuntimeLocation.Companion("com.kiyori.antigravityruntime")
        val state: RuntimeLifecycleState
        val summary: String
        val detail: String?
        val tone: RuntimeStatusTone
        val action: String

        when {
            checking -> {
                state = RuntimeLifecycleState.CHECKING
                summary = "正在检查组件与登录"
                detail = null
                tone = RuntimeStatusTone.INFO
                action = "查看"
            }
            componentIssue != null -> {
                val missing = componentIssue.contains("安装")
                state = if (missing) RuntimeLifecycleState.NOT_INSTALLED else RuntimeLifecycleState.ERROR
                summary = if (missing) "尚未安装配套组件" else "组件状态异常"
                detail = componentIssue
                tone = if (missing) RuntimeStatusTone.WARNING else RuntimeStatusTone.ERROR
                action = "查看组件"
            }
            !signedIn -> {
                state = RuntimeLifecycleState.LOGIN_REQUIRED
                summary = "Google 账号未登录"
                detail = "登录后可查看当前账号支持的模型，并使用 Antigravity 进行对话。"
                tone = RuntimeStatusTone.NEUTRAL
                action = "使用 Google 账号登录"
            }
            !sessionServiceSupported -> {
                state = RuntimeLifecycleState.PROTOCOL_UNVERIFIED
                summary = "已登录 · 配套组件仅支持账号检查"
                detail = "此配套组件仅支持账号检查。更新配套组件后可使用对话功能。"
                tone = RuntimeStatusTone.WARNING
                action = "查看配套组件"
            }
            catalogLoading -> {
                state = RuntimeLifecycleState.CHECKING
                summary = "已登录 · 正在读取可用模型"
                detail = null
                tone = RuntimeStatusTone.INFO
                action = "管理"
            }
            modelCount > 0 -> {
                state = RuntimeLifecycleState.READY
                summary = "已登录 · $modelCount 个模型可用"
                detail = "支持文字对话 · 使用当前 Google 账号额度"
                tone = RuntimeStatusTone.SUCCESS
                action = "管理"
            }
            catalogError != null -> {
                state = RuntimeLifecycleState.ERROR
                summary = "已登录 · 未能读取模型"
                detail = catalogError
                tone = RuntimeStatusTone.WARNING
                action = "刷新"
            }
            else -> {
                state = RuntimeLifecycleState.PROTOCOL_UNVERIFIED
                summary = "已登录 · 点击读取可用模型"
                detail = "当前登录尚未获取模型目录，可主动刷新以查看可用模型。"
                tone = RuntimeStatusTone.INFO
                action = "刷新模型"
            }
        }

        return RuntimeInstance(
            instanceId = "antigravity:companion",
            engineId = EngineId.ANTIGRAVITY,
            location = location,
            displayName = "Antigravity",
            version = cliVersion,
            lifecycleState = state,
            statusSummary = summary,
            detailReason = detail,
            tone = tone,
            canStartConversation = state == RuntimeLifecycleState.READY,
            primaryActionLabel = action,
        )
    }

    fun projectAntigravityPreview(): RuntimeInstance = RuntimeInstance(
        instanceId = "antigravity:preview",
        engineId = EngineId.ANTIGRAVITY,
        location = RuntimeLocation.Companion("com.kiyori.antigravityruntime"),
        displayName = "Antigravity",
        version = null,
        lifecycleState = RuntimeLifecycleState.PREVIEW_ONLY,
        statusSummary = "预览预留 · 独立 ACP 运行时开发中",
        detailReason = "已预留标准 ACP 协议、模型目录与跨运行时工作区接口，待独立运行时组件验收后开放。",
        tone = RuntimeStatusTone.NEUTRAL,
        canStartConversation = false,
        primaryActionLabel = "了解架构",
    )
}

/**
 * Semantic accent key for rendering consistent runtime badges across drawer rows, filter chips,
 * headers, workbench cards, and audit views without coupling capability code to Compose colors.
 */
enum class RuntimeBadgeAccent {
    BLUE,
    GREEN,
    PURPLE,
    CYAN,
    NEUTRAL,
}

/**
 * Single authoritative identity, UI badge, audit prefix, and collaboration capability descriptor
 * for every runtime engine in Kiyori.
 */
data class RuntimeProfile(
    val engineId: EngineId,
    val displayName: String,
    val shortBadgeLabel: String,
    val badgeAccent: RuntimeBadgeAccent,
    val auditActor: String,
    val auditEventPrefix: String,
    val auditPayloadLabel: String,
    val supportsLiveSteer: Boolean,
    val supportsPlanSync: Boolean,
    val supportsReverseHostTools: Boolean,
    val supportsCrossRuntimeDelegationOrigin: Boolean,
    val supportsCrossRuntimeDelegationTarget: Boolean,
    val displayOrder: Int,
)

object RuntimeProfiles {
    val KIYORI = RuntimeProfile(
        engineId = EngineId.KIYORI,
        displayName = "Kiyori",
        shortBadgeLabel = "Kiyori",
        badgeAccent = RuntimeBadgeAccent.BLUE,
        auditActor = "KIYORI",
        auditEventPrefix = "KIYORI",
        auditPayloadLabel = "kiyori_detail",
        supportsLiveSteer = false,
        supportsPlanSync = true,
        supportsReverseHostTools = true,
        supportsCrossRuntimeDelegationOrigin = true,
        supportsCrossRuntimeDelegationTarget = true,
        displayOrder = 0,
    )

    val CODEX = RuntimeProfile(
        engineId = EngineId.CODEX,
        displayName = "Codex",
        shortBadgeLabel = "Codex",
        badgeAccent = RuntimeBadgeAccent.GREEN,
        auditActor = "codex",
        auditEventPrefix = "CODEX",
        auditPayloadLabel = "codex_detail",
        supportsLiveSteer = true,
        supportsPlanSync = true,
        supportsReverseHostTools = true,
        supportsCrossRuntimeDelegationOrigin = true,
        supportsCrossRuntimeDelegationTarget = true,
        displayOrder = 1,
    )

    val ANTIGRAVITY = RuntimeProfile(
        engineId = EngineId.ANTIGRAVITY,
        displayName = "Antigravity",
        shortBadgeLabel = "Antigravity",
        badgeAccent = RuntimeBadgeAccent.PURPLE,
        auditActor = "antigravity",
        auditEventPrefix = "ANTIGRAVITY",
        auditPayloadLabel = "antigravity_detail",
        supportsLiveSteer = false,
        supportsPlanSync = true,
        supportsReverseHostTools = true,
        supportsCrossRuntimeDelegationOrigin = true,
        supportsCrossRuntimeDelegationTarget = true,
        displayOrder = 2,
    )

    val DEEPSEEK_HARNESS = RuntimeProfile(
        engineId = EngineId.DEEPSEEK_HARNESS,
        displayName = "DeepSeek Harness",
        shortBadgeLabel = "DSH",
        badgeAccent = RuntimeBadgeAccent.CYAN,
        auditActor = "deepseek_harness",
        auditEventPrefix = "DSH",
        auditPayloadLabel = "dsh_detail",
        supportsLiveSteer = false,
        supportsPlanSync = false,
        supportsReverseHostTools = false,
        supportsCrossRuntimeDelegationOrigin = false,
        supportsCrossRuntimeDelegationTarget = true,
        displayOrder = 3,
    )

    /** Primary three-runtime order presented in drawers and filter strips. */
    val primaryProfiles: List<RuntimeProfile> = listOf(KIYORI, CODEX, ANTIGRAVITY)

    val allKnownProfiles: List<RuntimeProfile> = listOf(KIYORI, CODEX, ANTIGRAVITY, DEEPSEEK_HARNESS)

    fun forEngine(engineId: EngineId?): RuntimeProfile = when (engineId) {
        null, EngineId.KIYORI -> KIYORI
        EngineId.CODEX -> CODEX
        EngineId.ANTIGRAVITY -> ANTIGRAVITY
        EngineId.DEEPSEEK_HARNESS -> DEEPSEEK_HARNESS
        else -> RuntimeProfile(
            engineId = engineId,
            displayName = engineId.value.ifBlank { "Kiyori" },
            shortBadgeLabel = engineId.value.ifBlank { "Kiyori" },
            badgeAccent = RuntimeBadgeAccent.NEUTRAL,
            auditActor = engineId.value.lowercase().ifBlank { "external" },
            auditEventPrefix = engineId.value.uppercase().replace(Regex("[^A-Z0-9]+"), "_").ifBlank { "EXTERNAL" },
            auditPayloadLabel = "${engineId.value.lowercase().ifBlank { "external" }}_detail",
            supportsLiveSteer = false,
            supportsPlanSync = false,
            supportsReverseHostTools = false,
            supportsCrossRuntimeDelegationOrigin = false,
            supportsCrossRuntimeDelegationTarget = false,
            displayOrder = 99,
        )
    }

    fun forEngineId(rawEngineId: String?): RuntimeProfile {
        val normalized = rawEngineId?.trim()?.lowercase().orEmpty()
        return when (normalized) {
            "", EngineId.KIYORI.value -> KIYORI
            EngineId.CODEX.value -> CODEX
            EngineId.ANTIGRAVITY.value -> ANTIGRAVITY
            EngineId.DEEPSEEK_HARNESS.value -> DEEPSEEK_HARNESS
            else -> forEngine(EngineId(normalized))
        }
    }
}
