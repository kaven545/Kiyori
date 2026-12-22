package com.kiyori.capability.engines

/**
 * Unified 5-state capability evidence model intersected across:
 * Runtime -> Host instance -> Account workspace -> Model -> Turn policy -> Declared tools (Section B4).
 */
enum class CapabilityEvidenceState {
    SUPPORTED,
    UNSUPPORTED,
    UNKNOWN,
    STALE,
    BLOCKED,
}

data class CapabilityEvidenceValue(
    val state: CapabilityEvidenceState,
    val reasonCode: String? = null,
    val observedAtMillis: Long = 0L,
    val source: String = "local",
    val remediationAction: NextAction? = null,
) {
    val isActionable: Boolean get() = state == CapabilityEvidenceState.SUPPORTED
}

/**
 * Single authoritative capability evaluation exported to model panel, preflight admission,
 * and tool catalog so UI and runtime never maintain separate permission matrices.
 */
data class RuntimeCapabilityDecision(
    val canSend: Boolean,
    val blockCode: BlockCode? = null,
    val nextAction: NextAction? = null,
    val textChat: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.SUPPORTED),
    val imageInput: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNKNOWN),
    val nativeImageGeneration: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNSUPPORTED),
    val hostImageGeneration: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNSUPPORTED),
    val webSearch: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNSUPPORTED),
    val hostTools: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNSUPPORTED),
    val fastSpeedTier: CapabilityEvidenceValue = CapabilityEvidenceValue(CapabilityEvidenceState.UNSUPPORTED),
) {
    companion object {
        /**
         * Explicit deny/block always wins; unknown mutating/billable/remote capabilities fail closed.
         */
        fun intersect(
            vararg evidences: CapabilityEvidenceValue,
            requireExplicitSupport: Boolean = true,
        ): CapabilityEvidenceValue {
            evidences.firstOrNull { it.state == CapabilityEvidenceState.BLOCKED }?.let { return it }
            evidences.firstOrNull { it.state == CapabilityEvidenceState.UNSUPPORTED }?.let { return it }
            evidences.firstOrNull { it.state == CapabilityEvidenceState.STALE }?.let { return it }
            evidences.firstOrNull { it.state == CapabilityEvidenceState.UNKNOWN }?.let {
                return if (requireExplicitSupport) it else CapabilityEvidenceValue(CapabilityEvidenceState.SUPPORTED)
            }
            return evidences.lastOrNull() ?: CapabilityEvidenceValue(CapabilityEvidenceState.UNKNOWN)
        }
    }
}
