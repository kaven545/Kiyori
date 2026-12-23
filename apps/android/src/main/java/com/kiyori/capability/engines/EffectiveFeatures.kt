package com.kiyori.capability.engines

/**
 * Six independent verification dimensions required to compute effective runtime features
 * (Chapter 02.5). Empty evidence NEVER yields [CapabilityEvidenceState.SUPPORTED].
 */
enum class FeatureDimension {
    INSTANCE,
    ACCOUNT,
    MODEL,
    SESSION,
    ENVIRONMENT,
    RUNTIME,
}

/**
 * Structured evidence record scoped to a single [FeatureDimension] with revision and expiry.
 */
data class FeatureEvidenceRecord(
    val dimension: FeatureDimension,
    val value: CapabilityEvidenceValue,
    val subjectRef: String,
    val revision: Long = 0L,
    val expiresAtMillis: Long? = null,
) {
    fun evaluateAt(nowMillis: Long): CapabilityEvidenceValue {
        if (expiresAtMillis != null && nowMillis > expiresAtMillis && value.state == CapabilityEvidenceState.SUPPORTED) {
            return value.copy(state = CapabilityEvidenceState.STALE, reasonCode = "EVIDENCE_EXPIRED")
        }
        return value
    }
}

/**
 * Separates static capability (`supported`), user/policy enablement (`enabled`),
 * and live operational availability (`availableNow`) so UI shows actionable remediation
 * without conflating "offline" or "user disabled" with "model unsupported" (Chapter 02.5).
 */
data class FeatureAvailability(
    val supported: CapabilityEvidenceValue,
    val enabled: CapabilityEvidenceValue,
    val availableNow: CapabilityEvidenceValue,
) {
    val effective: CapabilityEvidenceValue
        get() = RuntimeCapabilityDecision.intersect(supported, enabled, availableNow, requireExplicitSupport = true)

    val isActionable: Boolean
        get() = effective.state == CapabilityEvidenceState.SUPPORTED

    val primaryRemediation: NextAction?
        get() = availableNow.remediationAction
            ?: enabled.remediationAction
            ?: supported.remediationAction
}

/**
 * Unified, evidence-backed feature matrix shared across Model Picker UI, tool catalog
 * declarations, and runtime admission (Chapter 02.5 & 03.1).
 *
 * Explicitly separates the 5 independent predicates:
 * - [visionInput]
 * - [nativeWebSearch]
 * - [hostWebSearch]
 * - [nativeImageGeneration]
 * - [hostImageGeneration]
 *
 * Vision input NEVER implies image generation; web fetch NEVER implies web search.
 */
data class EffectiveFeatures(
    val cacheKey: FeatureCacheKey,
    val computedAtMillis: Long,
    val textChat: FeatureAvailability,
    val visionInput: FeatureAvailability,
    val nativeWebSearch: FeatureAvailability,
    val hostWebSearch: FeatureAvailability,
    val nativeImageGeneration: FeatureAvailability,
    val hostImageGeneration: FeatureAvailability,
    val hostTools: FeatureAvailability,
    val workspaceWrite: FeatureAvailability,
    val terminalExec: FeatureAvailability,
    val fastSpeedTier: FeatureAvailability,
) {
    fun toRuntimeCapabilityDecision(
        canSend: Boolean,
        blockCode: BlockCode? = null,
        nextAction: NextAction? = null,
    ): RuntimeCapabilityDecision = RuntimeCapabilityDecision(
        canSend = canSend,
        blockCode = blockCode,
        nextAction = nextAction,
        textChat = textChat.effective,
        imageInput = visionInput.effective,
        nativeImageGeneration = nativeImageGeneration.effective,
        hostImageGeneration = hostImageGeneration.effective,
        webSearch = RuntimeCapabilityDecision.intersect(
            nativeWebSearch.effective,
            requireExplicitSupport = true,
        ).let { native ->
            if (native.isActionable) native else hostWebSearch.effective
        },
        hostTools = hostTools.effective,
        fastSpeedTier = fastSpeedTier.effective,
    )

    companion object {
        fun intersectRecords(
            records: List<FeatureEvidenceRecord>,
            nowMillis: Long,
            requireExplicitSupport: Boolean = true,
        ): CapabilityEvidenceValue {
            if (records.isEmpty()) {
                return CapabilityEvidenceValue(
                    state = CapabilityEvidenceState.UNKNOWN,
                    reasonCode = "NO_EVIDENCE",
                    observedAtMillis = nowMillis,
                )
            }
            val evaluated = records.map { it.evaluateAt(nowMillis) }.toTypedArray()
            return RuntimeCapabilityDecision.intersect(*evaluated, requireExplicitSupport = requireExplicitSupport)
        }

        fun unknown(nowMillis: Long, reasonCode: String = "NO_EVIDENCE"): FeatureAvailability {
            val u = CapabilityEvidenceValue(
                state = CapabilityEvidenceState.UNKNOWN,
                reasonCode = reasonCode,
                observedAtMillis = nowMillis,
            )
            return FeatureAvailability(supported = u, enabled = u, availableNow = u)
        }

        fun unsupported(
            nowMillis: Long,
            reasonCode: String,
            remediation: NextAction? = null,
        ): FeatureAvailability {
            val v = CapabilityEvidenceValue(
                state = CapabilityEvidenceState.UNSUPPORTED,
                reasonCode = reasonCode,
                observedAtMillis = nowMillis,
                remediationAction = remediation,
            )
            return FeatureAvailability(supported = v, enabled = v, availableNow = v)
        }
    }
}

/**
 * Full multi-axis cache key preventing stale capabilities from crossing instance reinstalls,
 * account rotations, backup restores, workspace switches, or policy changes (Chapter 02.5).
 */
data class FeatureCacheKey(
    val instance: InstanceKey,
    val accountRef: String,
    val grantEpoch: Long,
    val restoreGeneration: String,
    val billingWorkspaceRef: String,
    val modelId: String,
    val policyRevision: Long,
)
