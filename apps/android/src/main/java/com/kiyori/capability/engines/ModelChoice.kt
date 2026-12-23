package com.kiyori.capability.engines

/**
 * Stable identity tuple for a selectable model row (Chapter 02.4 & 03.2).
 *
 * Guarantees:
 * - Same display title across different configs, accounts, or billing workspaces produces distinct keys.
 * - Consecutive catalog refreshes preserve stable row keys (auth epoch & catalog revision live in [VersionStamp]).
 * - Never embeds raw secrets, API keys, or raw emails.
 */
data class ChoiceKey(
    val engine: EngineId,
    val instance: InstanceKey,
    val fundingKind: String,
    val ownerRef: String,
    val providerRef: String,
    val modelId: String,
    val immutablePresetId: String? = null,
) {
    val stableId: String
        get() = buildString {
            append(engine.value).append('|')
            append(instance.runtime.value).append('@').append(instance.localRef).append('|')
            append(fundingKind).append('|')
            append(ownerRef).append('|')
            append(providerRef).append('|')
            append(modelId)
            if (!immutablePresetId.isNullOrBlank()) {
                append('|').append(immutablePresetId)
            }
        }
}

enum class ModelRowGroup {
    CURRENT,
    FAVORITES,
    RECENT,
    AVAILABLE,
    LEGACY_COMPAT,
    NEEDS_REPAIR,
}

enum class ModelRowStatus {
    READY,
    NEEDS_CONSENT,
    BRANCH_REQUIRED,
    UNAVAILABLE,
    NEEDS_REPAIR,
    CORRUPTED,
}

enum class ModelRowIconKind {
    CLOUD,
    SPARK,
    DEVICE,
    CODE,
    HOST,
    WARNING,
}

/**
 * Immutable, secret-free UI projection of a single row in the unified Model & Runtime Picker
 * (Chapter 03.2 & 04.1).
 */
data class ModelRow(
    val rowKey: ChoiceKey,
    val group: ModelRowGroup,
    val title: String,
    val subtitle: String,
    val iconKind: ModelRowIconKind,
    val status: ModelRowStatus,
    val supportedEfforts: List<String> = emptyList(),
    val supportsPriorityTier: Boolean = false,
    val costNotice: String? = null,
    val capabilitySummary: String? = null,
    val isSelected: Boolean = false,
    val isFavorite: Boolean = false,
    val unavailableReason: String? = null,
    val remediationAction: NextAction? = null,
    val directoryRevision: Long = 0L,
    val fundingRef: FundingRef? = null,
    val rawConfigId: String? = null,
    val rawModelIndex: Int? = null,
    val rawRequestModelId: String = rowKey.modelId,
) {
    val isLegacyCompat: Boolean
        get() = group == ModelRowGroup.LEGACY_COMPAT
}

/**
 * Snapshot-versioned paginated view of a runtime tab's model directory (Chapter 03.2 / B02-11).
 */
data class ModelDirectoryPage(
    val engineId: EngineId,
    val snapshotVersion: Long,
    val catalogComplete: Boolean,
    val rows: List<ModelRow>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val contextSummary: String = "",
    val warningBanner: String? = null,
)

/**
 * Explicit user choice commit command carrying [VersionStamp] CAS expectations and an idempotency
 * [operationId] (Chapter 02.4 & 03.4).
 */
data class CommitChoice(
    val chatId: String,
    val expected: VersionStamp,
    val key: ChoiceKey,
    val effort: String? = null,
    val serviceTier: String? = null,
    val confirmationRef: String? = null,
    val operationId: String,
)

/**
 * Short-lived, single-use confirmation token bound to the exact before/after choice, funding
 * scope, chat, and choice revision (Chapter 03.4). Invalidated on account switch or expiry.
 */
data class ChoiceConsentToken(
    val tokenId: String,
    val chatId: String,
    val fromKey: ChoiceKey?,
    val toKey: ChoiceKey,
    val fundingKind: String,
    val expectedChoiceRev: Long,
    val issuedAtMillis: Long,
    val expiresAtMillis: Long,
) {
    fun isValidFor(
        chatId: String,
        toKey: ChoiceKey,
        currentChoiceRev: Long,
        nowMillis: Long,
    ): Boolean = this.chatId == chatId &&
        this.toKey == toKey &&
        this.expectedChoiceRev == currentChoiceRev &&
        nowMillis <= expiresAtMillis
}

/**
 * Read-only impact preview computed BEFORE mutating persistence or closing the picker.
 */
sealed interface ChoiceImpact {
    data object Allowed : ChoiceImpact
    data object AlreadySelected : ChoiceImpact
    data class RequiresConsent(
        val title: String,
        val body: String,
        val billingScope: String,
        val targetModelLabel: String,
        val token: ChoiceConsentToken,
    ) : ChoiceImpact

    data class BranchRequired(
        val title: String,
        val body: String,
        val fromEngine: EngineId,
        val toEngine: EngineId,
        val targetModelLabel: String,
        val targetSourceLabel: String,
        val keepsDraftOnly: Boolean = true,
    ) : ChoiceImpact

    data class Blocked(
        val reasonCode: String,
        val message: String,
        val action: NextAction? = null,
    ) : ChoiceImpact
}

/**
 * Final outcome of executing a [CommitChoice] transaction.
 */
sealed interface ChoiceCommitResult {
    data class Committed(
        val newRevision: Long,
        val selectedKey: ChoiceKey,
        val effort: String?,
        val serviceTier: String?,
    ) : ChoiceCommitResult

    data object NoOpAlreadySelected : ChoiceCommitResult
    data class StaleVersion(val currentRevision: Long, val safeSummary: String) : ChoiceCommitResult
    data class MissingModel(val key: ChoiceKey) : ChoiceCommitResult
    data class NeedsConsent(val impact: ChoiceImpact.RequiresConsent) : ChoiceCommitResult
    data class NeedsBranch(val impact: ChoiceImpact.BranchRequired) : ChoiceCommitResult
    data class Blocked(val impact: ChoiceImpact.Blocked) : ChoiceCommitResult
}
