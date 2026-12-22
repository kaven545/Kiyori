package com.kiyori.capability.engines

/**
 * Single authoritative derivation of provider and partition from a verified [FundingRef].
 * Never mixes `chatgpt_plan` funding with an official managed partition.
 * Contains local partition/registration references — NEVER log directly via `toString()`.
 */
class CodexSource private constructor(
    val funding: FundingRef,
    val partition: String,
    val epoch: Long,
    val provider: String,
) {
    val isManagedOfficial: Boolean
        get() = funding is FundingRef.CodexManaged

    override fun toString(): String =
        "CodexSource(kind=${funding.kindId}, provider=$provider, epoch=$epoch)"

    companion object {
        fun resolve(funding: FundingRef): CodexSource = when (funding) {
            is FundingRef.ChatGptPlan -> CodexSource(
                funding = funding,
                partition = funding.registration.value,
                epoch = funding.grantEpoch,
                provider = "openai_chatgpt_plan",
            )
            is FundingRef.CodexManaged -> CodexSource(
                funding = funding,
                partition = funding.partitionId,
                epoch = funding.grantEpoch,
                provider = "openai",
            )
            else -> error("INVALID_CODEX_SOURCE:${funding.kindId}")
        }
    }
}

/**
 * Typed snapshot of a verified Codex Official Login (`codex_managed`) connection,
 * consumed by pure planning (`ResolveTurnPlan` / `PrepareTurnUseCase`) without I/O.
 */
data class ManagedCodexConnectionSnapshot(
    val partitionId: String,
    val grantEpoch: Long,
    val displayLabel: String,
    val workspaceName: String? = null,
    val ready: Boolean = true,
    val catalogComplete: Boolean = true,
    val modelIds: Set<String> = emptySet(),
    val serviceTiersByModel: Map<String, Set<String>> = emptyMap(),
    val lastVerifiedAtMillis: Long = 0L,
)
