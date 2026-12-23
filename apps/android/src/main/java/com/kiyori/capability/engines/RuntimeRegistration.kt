package com.kiyori.capability.engines

/**
 * Deployment & distribution model for a registered runtime instance (Chapter 02 & 09).
 */
enum class RuntimeDistribution {
    BUILT_IN,
    COMPANION,
    EXISTING_SERVICE,
    REMOTE_HOST,
}

/**
 * Transport mechanism connecting Kiyori host to a runtime instance.
 */
enum class RuntimeTransportKind {
    IN_PROCESS,
    BINDER_PIPE,
    LOOPBACK_MUX,
    STDIO,
    REMOTE_CONTROLLED,
}

/**
 * Product maturity tier. Only [PRODUCTION] and explicitly-labelled [EXPERIMENTAL] adapters
 * appear in release UI; [PREVIEW_ONLY] and [TEST_ONLY] never enter release search or routing.
 */
enum class RuntimeProductTier {
    PRODUCTION,
    EXPERIMENTAL,
    PREVIEW_ONLY,
    TEST_ONLY,
}

/**
 * Supported session lifecycle operations advertised by a runtime protocol.
 */
enum class RuntimeSessionMode {
    NEW,
    LOAD,
    RESUME,
    FORK,
    STEER,
    COMPACT,
}

/**
 * Stable identity for a concrete runtime installation or paired host instance.
 * Package updates / reinstalls increment [installRev] and invalidate stale readiness caches.
 */
data class InstanceKey(
    val runtime: RuntimeId,
    val localRef: String,
    val installRev: Long,
) {
    init {
        require(localRef.isNotBlank()) { "InstanceKey.localRef must not be blank" }
    }
}

/**
 * Pure static registration describing one engine/runtime entry in [TrustedEngineRegistry].
 * All UI tabs, capability probes, admission checks, and recovery handlers derive from this
 * single registration so there is never an implicit `else` fallback.
 */
data class RuntimeRegistration(
    val engineId: EngineId,
    val runtimeId: RuntimeId,
    val displayName: String,
    val distribution: RuntimeDistribution,
    val transport: RuntimeTransportKind,
    val productTier: RuntimeProductTier,
    val supportedFundingKinds: Set<String>,
    val supportedOrigins: Set<EntryOrigin>,
    val minProtocolVersion: String,
    val maxProtocolVersion: String,
    val sessionModes: Set<RuntimeSessionMode>,
    val supportsWorkspaceBroker: Boolean,
    val maxConcurrentSessions: Int = 1,
    val defaultInstanceRef: String = "local",
) {
    val isProductionSelectable: Boolean
        get() = productTier == RuntimeProductTier.PRODUCTION || productTier == RuntimeProductTier.EXPERIMENTAL

    fun supports(origin: EntryOrigin, funding: FundingRef): Boolean =
        origin in supportedOrigins && funding.kindId in supportedFundingKinds

    fun instanceKey(installRev: Long = 1L, localRef: String = defaultInstanceRef): InstanceKey =
        InstanceKey(runtime = runtimeId, localRef = localRef, installRev = installRev)

    companion object {
        private val INTERACTIVE_ORIGINS: Set<EntryOrigin> = setOf(
            EntryOrigin.FOREGROUND_COMPOSER,
            EntryOrigin.PROJECT_ACTION,
            EntryOrigin.QUEUED_USER_CONFIRMED,
        )

        val BUILTIN_KIYORI = RuntimeRegistration(
            engineId = EngineId.KIYORI,
            runtimeId = RuntimeId.BUILTIN_KIYORI,
            displayName = "Kiyori",
            distribution = RuntimeDistribution.BUILT_IN,
            transport = RuntimeTransportKind.IN_PROCESS,
            productTier = RuntimeProductTier.PRODUCTION,
            supportedFundingKinds = setOf("existing_config", "chatgpt_plan"),
            supportedOrigins = EntryOrigin.entries.toSet(),
            minProtocolVersion = "1.0",
            maxProtocolVersion = "1.0",
            sessionModes = setOf(RuntimeSessionMode.NEW, RuntimeSessionMode.RESUME, RuntimeSessionMode.FORK),
            supportsWorkspaceBroker = true,
            maxConcurrentSessions = Int.MAX_VALUE,
            defaultInstanceRef = "builtin",
        )

        val COMPANION_CODEX = RuntimeRegistration(
            engineId = EngineId.CODEX,
            runtimeId = RuntimeId.COMPANION_CODEX,
            displayName = "Codex",
            distribution = RuntimeDistribution.COMPANION,
            transport = RuntimeTransportKind.BINDER_PIPE,
            productTier = RuntimeProductTier.PRODUCTION,
            supportedFundingKinds = setOf("codex_managed", "chatgpt_plan"),
            supportedOrigins = INTERACTIVE_ORIGINS,
            minProtocolVersion = "1.0",
            maxProtocolVersion = "1.1",
            sessionModes = setOf(
                RuntimeSessionMode.NEW,
                RuntimeSessionMode.RESUME,
                RuntimeSessionMode.STEER,
                RuntimeSessionMode.COMPACT,
            ),
            supportsWorkspaceBroker = true,
            maxConcurrentSessions = 1,
            defaultInstanceRef = "com.kiyori.codexruntime",
        )

        val LOCAL_DSH = RuntimeRegistration(
            engineId = EngineId.DEEPSEEK_HARNESS,
            runtimeId = RuntimeId.LOCAL_DSH_HOST,
            displayName = "DSH",
            distribution = RuntimeDistribution.EXISTING_SERVICE,
            transport = RuntimeTransportKind.LOOPBACK_MUX,
            productTier = RuntimeProductTier.EXPERIMENTAL,
            supportedFundingKinds = setOf("host_account"),
            supportedOrigins = INTERACTIVE_ORIGINS,
            minProtocolVersion = "1.0",
            maxProtocolVersion = "1.0",
            sessionModes = setOf(RuntimeSessionMode.NEW, RuntimeSessionMode.RESUME),
            supportsWorkspaceBroker = false,
            maxConcurrentSessions = 1,
            defaultInstanceRef = "127.0.0.1",
        )

        val COMPANION_ANTIGRAVITY = RuntimeRegistration(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            displayName = "Antigravity",
            distribution = RuntimeDistribution.COMPANION,
            transport = RuntimeTransportKind.BINDER_PIPE,
            productTier = RuntimeProductTier.EXPERIMENTAL,
            supportedFundingKinds = setOf("host_account"),
            supportedOrigins = INTERACTIVE_ORIGINS,
            minProtocolVersion = "1.0",
            maxProtocolVersion = "1.0",
            sessionModes = setOf(RuntimeSessionMode.NEW, RuntimeSessionMode.LOAD, RuntimeSessionMode.RESUME),
            supportsWorkspaceBroker = false,
            maxConcurrentSessions = 1,
            defaultInstanceRef = "com.kiyori.antigravityruntime",
        )

        val PREVIEW_ANTIGRAVITY = RuntimeRegistration(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            displayName = "Antigravity",
            distribution = RuntimeDistribution.COMPANION,
            transport = RuntimeTransportKind.BINDER_PIPE,
            productTier = RuntimeProductTier.PREVIEW_ONLY,
            supportedFundingKinds = emptySet(),
            supportedOrigins = emptySet(),
            minProtocolVersion = "1.0",
            maxProtocolVersion = "1.0",
            sessionModes = setOf(RuntimeSessionMode.NEW, RuntimeSessionMode.LOAD, RuntimeSessionMode.RESUME),
            supportsWorkspaceBroker = false,
            maxConcurrentSessions = 1,
            defaultInstanceRef = "com.kiyori.antigravityruntime",
        )
    }
}

/**
 * Immutable ownership anchor binding a turn/run to a specific assistant message & variant row
 * in Room (Chapter 02.4 & 08.2). Prevents late delivery from overwriting manual edits or
 * mutating the wrong variant when the user switches displayed variants.
 */
data class MessageTarget(
    val turnKey: String,
    val chatId: String,
    val messageId: Long,
    val variantId: Long?,
    val variantIndexAtStart: Int,
    val messageTimestamp: Long,
    val generation: Long = 1L,
    val expectedMessageRev: Long = 0L,
    val expectedVariantRev: Long? = null,
)
