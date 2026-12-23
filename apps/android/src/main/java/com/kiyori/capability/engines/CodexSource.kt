package com.kiyori.capability.engines

import com.kiyori.capability.accounts.ConnectionId
import java.security.MessageDigest

/**
 * High-level execution classification separating built-in Kiyori configs, direct native
 * ChatGPT Plan (`BuiltInPlan`), and external hosted runtimes without ever conflating `bound`
 * with `usesHostedRunner`.
 */
enum class ExecutionKind {
    BUILTIN_EXISTING,
    BUILTIN_PLAN,
    HOSTED_CODEX,
    HOSTED_DSH,
    HOSTED_ACP,
    UNKNOWN,
    ;

    val usesHostedRunner: Boolean
        get() = this == HOSTED_CODEX || this == HOSTED_DSH || this == HOSTED_ACP

    val requiresFrozenSelection: Boolean
        get() = this != BUILTIN_EXISTING && this != UNKNOWN
}

/**
 * Multi-dimensional opaque identity key for account quota caching and push routing.
 * Never embeds chatId (conversation is a UI target, not a billing bucket) and never embeds
 * raw email or workspace display strings into filenames.
 */
@kotlinx.serialization.Serializable
data class QuotaKey(
    val runtimeId: String,
    val fundingKind: String,
    val opaqueAccountRef: String,
    val grantEpoch: Long,
    val restoreGeneration: String,
    val billingWorkspaceRef: String? = null,
) {
    init {
        require(runtimeId.isNotBlank()) { "runtimeId must not be blank" }
        require(fundingKind.isNotBlank()) { "fundingKind must not be blank" }
        require(opaqueAccountRef.isNotBlank()) { "opaqueAccountRef must not be blank" }
        require(grantEpoch > 0L) { "grantEpoch must be positive" }
        require(restoreGeneration.isNotBlank()) { "restoreGeneration must not be blank" }
    }

    /** Deterministic opaque storage slot filename token (SHA-256 hex prefix, zero PII). */
    fun toOpaqueSlotId(): String {
        val raw = buildString {
            append(runtimeId).append('|')
            append(fundingKind).append('|')
            append(opaqueAccountRef).append('|')
            append(grantEpoch).append('|')
            append(restoreGeneration).append('|')
            append(billingWorkspaceRef.orEmpty())
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(40)
    }

    override fun toString(): String =
        "QuotaKey(runtime=$runtimeId, kind=$fundingKind, epoch=$grantEpoch, slot=${toOpaqueSlotId().take(8)})"
}

/**
 * Classification result for persisted binding/link records (S04 / S08 audit & quarantine).
 */
sealed interface BindingLinkClassification {
    data class Valid(
        val executionKind: ExecutionKind,
        val funding: FundingRef,
        val normalizedManagedLoginId: String? = null,
    ) : BindingLinkClassification

    data class Quarantined(
        val code: String,
        val userFacingReason: String,
    ) : BindingLinkClassification
}

/**
 * Pure audit & normalization classifier for persisted binding records.
 *
 * Guarantees:
 * - Valid `codex_managed` bindings where `registrationId == managedLoginId` or one is legacy-null
 *   are accepted and normalized cleanly, requiring a valid positive `grantEpoch`.
 * - Legacy hybrid `chatgpt_plan` bindings carrying a non-null `managedLoginId` are QUARANTINED
 *   (`HYBRID_LEGACY_MANAGED_LINK`) so they can never silently borrow another account's credentials.
 * - Missing/non-positive `grantEpoch` on account-backed bindings is QUARANTINED (`MISSING_GRANT_EPOCH`).
 * - Uncommitted or mismatched links are QUARANTINED (`BINDING_CORRUPTED`).
 */
object BindingSourceClassifier {
    fun classify(
        entityEngineId: String,
        entityFundingKind: String,
        linkEngineId: String,
        linkFundingKind: String,
        registrationId: String?,
        managedLoginId: String?,
        grantEpoch: Long?,
        configId: String?,
        committed: Boolean,
        corrupted: Boolean,
    ): BindingLinkClassification {
        if (corrupted || !committed || entityEngineId != linkEngineId || entityFundingKind != linkFundingKind) {
            return BindingLinkClassification.Quarantined(
                code = "BINDING_CORRUPTED",
                userFacingReason = "这条对话的绑定记录不完整，请核对连接或新建对话。",
            )
        }
        val cleanReg = registrationId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanManaged = managedLoginId?.trim()?.takeIf { it.isNotEmpty() }
        val validEpoch = grantEpoch?.takeIf { it > 0L }

        return when (entityEngineId) {
            EngineId.KIYORI.value -> when (entityFundingKind) {
                "existing_config" -> {
                    if (cleanManaged != null) {
                        BindingLinkClassification.Quarantined(
                            code = "HYBRID_LEGACY_MANAGED_LINK",
                            userFacingReason = "这条对话的登录来源需要核对，请检查原连接或新建对话。",
                        )
                    } else {
                        BindingLinkClassification.Valid(
                            executionKind = ExecutionKind.BUILTIN_EXISTING,
                            funding = FundingRef.ExistingConfig(
                                configId = configId ?: "default",
                                revision = "0",
                                displayAlias = "Kiyori",
                            ),
                        )
                    }
                }
                "chatgpt_plan" -> when {
                    cleanManaged != null -> BindingLinkClassification.Quarantined(
                        code = "HYBRID_LEGACY_MANAGED_LINK",
                        userFacingReason = "这条对话的登录来源需要核对，请检查原连接或新建对话。",
                    )
                    cleanReg == null -> BindingLinkClassification.Quarantined(
                        code = "MISSING_REGISTRATION_ID",
                        userFacingReason = "这条对话缺少原账号标识，请核对连接或新建对话。",
                    )
                    validEpoch == null -> BindingLinkClassification.Quarantined(
                        code = "MISSING_GRANT_EPOCH",
                        userFacingReason = "这条对话缺少有效的授权版本，请核对连接或新建对话。",
                    )
                    else -> BindingLinkClassification.Valid(
                        executionKind = ExecutionKind.BUILTIN_PLAN,
                        funding = FundingRef.ChatGptPlan(ConnectionId(cleanReg), validEpoch, "ChatGPT"),
                    )
                }
                else -> BindingLinkClassification.Quarantined(
                    code = "UNKNOWN_FUNDING_COMBINATION",
                    userFacingReason = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
                )
            }

            EngineId.CODEX.value -> when (entityFundingKind) {
                "codex_managed" -> {
                    if (cleanReg != null && cleanManaged != null && cleanReg != cleanManaged) {
                        BindingLinkClassification.Quarantined(
                            code = "CONFLICTING_MANAGED_PARTITIONS",
                            userFacingReason = "这条对话的官方登录分区记录冲突，请核对连接或新建对话。",
                        )
                    } else {
                        val partition = cleanManaged ?: cleanReg
                        when {
                            partition == null -> BindingLinkClassification.Quarantined(
                                code = "MISSING_MANAGED_PARTITION",
                                userFacingReason = "这条对话缺少官方登录分区标识，请核对连接或新建对话。",
                            )
                            validEpoch == null -> BindingLinkClassification.Quarantined(
                                code = "MISSING_GRANT_EPOCH",
                                userFacingReason = "这条对话缺少官方登录的授权版本，请核对连接或新建对话。",
                            )
                            else -> BindingLinkClassification.Valid(
                                executionKind = ExecutionKind.HOSTED_CODEX,
                                funding = FundingRef.CodexManaged(
                                    partitionId = partition,
                                    grantEpoch = validEpoch,
                                    workspaceAlias = "Codex 官方登录",
                                ),
                                normalizedManagedLoginId = partition,
                            )
                        }
                    }
                }
                "chatgpt_plan" -> when {
                    cleanManaged != null -> BindingLinkClassification.Quarantined(
                        code = "HYBRID_LEGACY_MANAGED_LINK",
                        userFacingReason = "这条对话的登录来源需要核对（存在旧版混合标记），请核对原连接或新建对话。",
                    )
                    cleanReg == null -> BindingLinkClassification.Quarantined(
                        code = "MISSING_REGISTRATION_ID",
                        userFacingReason = "这条对话缺少原账号标识，请核对连接或新建对话。",
                    )
                    validEpoch == null -> BindingLinkClassification.Quarantined(
                        code = "MISSING_GRANT_EPOCH",
                        userFacingReason = "这条对话缺少有效的授权版本，请核对连接或新建对话。",
                    )
                    else -> BindingLinkClassification.Valid(
                        executionKind = ExecutionKind.HOSTED_CODEX,
                        funding = FundingRef.ChatGptPlan(ConnectionId(cleanReg), validEpoch, "ChatGPT"),
                    )
                }
                else -> BindingLinkClassification.Quarantined(
                    code = "UNKNOWN_FUNDING_COMBINATION",
                    userFacingReason = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
                )
            }

            EngineId.DEEPSEEK_HARNESS.value -> when {
                entityFundingKind != "host_account" || cleanManaged != null -> BindingLinkClassification.Quarantined(
                    code = "UNKNOWN_FUNDING_COMBINATION",
                    userFacingReason = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
                )
                cleanReg == null || validEpoch == null -> BindingLinkClassification.Quarantined(
                    code = "MISSING_GRANT_EPOCH",
                    userFacingReason = "这条对话缺少有效的主机连接授权版本，请重新配对或新建对话。",
                )
                else -> BindingLinkClassification.Valid(
                    executionKind = ExecutionKind.HOSTED_DSH,
                    funding = FundingRef.HostAccount(
                        runtime = RuntimeId.LOCAL_DSH_HOST,
                        registration = ConnectionId(cleanReg),
                        grantEpoch = validEpoch,
                        displayAlias = "DeepSeek Harness",
                    ),
                )
            }

            EngineId.ANTIGRAVITY.value -> when {
                entityFundingKind != "host_account" || cleanManaged != null -> BindingLinkClassification.Quarantined(
                    code = "UNKNOWN_FUNDING_COMBINATION",
                    userFacingReason = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
                )
                cleanReg == null || validEpoch == null -> BindingLinkClassification.Quarantined(
                    code = "MISSING_GRANT_EPOCH",
                    userFacingReason = "这条对话缺少有效的 Google 登录授权版本，请重新验证或新建分支。",
                )
                else -> BindingLinkClassification.Valid(
                    executionKind = ExecutionKind.HOSTED_ACP,
                    funding = FundingRef.HostAccount(
                        runtime = RuntimeId.ACP_ANTIGRAVITY,
                        registration = ConnectionId(cleanReg),
                        grantEpoch = validEpoch,
                        displayAlias = "Antigravity",
                    ),
                )
            }

            else -> BindingLinkClassification.Quarantined(
                code = "UNKNOWN_BOUND_ENGINE:$entityEngineId",
                userFacingReason = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
            )
        }
    }
}

/**
 * Single authoritative derivation of provider, partition, epoch, and [QuotaKey] from a verified [FundingRef].
 * Never mixes `chatgpt_plan` funding with an official managed partition.
 * Contains local partition/registration references — NEVER log directly via `toString()`.
 */
class CodexSource private constructor(
    val funding: FundingRef,
    val partition: String,
    val epoch: Long,
    val provider: String,
    val displayAlias: String,
) {
    val isManagedOfficial: Boolean
        get() = funding is FundingRef.CodexManaged

    val isChatGptPlan: Boolean
        get() = funding is FundingRef.ChatGptPlan

    val managedLoginIdOrNull: String?
        get() = (funding as? FundingRef.CodexManaged)?.partitionId

    fun toQuotaKey(
        restoreGeneration: String,
        billingWorkspaceRef: String? = null,
    ): QuotaKey = QuotaKey(
        runtimeId = RuntimeId.COMPANION_CODEX.value,
        fundingKind = funding.kindId,
        opaqueAccountRef = partition,
        grantEpoch = epoch,
        restoreGeneration = restoreGeneration,
        billingWorkspaceRef = billingWorkspaceRef,
    )

    override fun toString(): String =
        "CodexSource(kind=${funding.kindId}, provider=$provider, epoch=$epoch)"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CodexSource) return false
        return funding == other.funding &&
            partition == other.partition &&
            epoch == other.epoch &&
            provider == other.provider
    }

    override fun hashCode(): Int {
        var result = funding.hashCode()
        result = 31 * result + partition.hashCode()
        result = 31 * result + epoch.hashCode()
        result = 31 * result + provider.hashCode()
        return result
    }

    companion object {
        fun resolve(funding: FundingRef): CodexSource = when (funding) {
            is FundingRef.ChatGptPlan -> {
                require(funding.registration.value.isNotBlank()) { "INVALID_CODEX_SOURCE:EMPTY_REG" }
                require(funding.grantEpoch > 0L) { "INVALID_CODEX_SOURCE:INVALID_EPOCH" }
                CodexSource(
                    funding = funding,
                    partition = funding.registration.value,
                    epoch = funding.grantEpoch,
                    provider = "openai_chatgpt_plan",
                    displayAlias = funding.workspaceAlias.ifBlank { "ChatGPT 套餐" },
                )
            }
            is FundingRef.CodexManaged -> {
                require(funding.partitionId.isNotBlank()) { "INVALID_CODEX_SOURCE:EMPTY_PARTITION" }
                require(funding.grantEpoch > 0L) { "INVALID_CODEX_SOURCE:INVALID_EPOCH" }
                CodexSource(
                    funding = funding,
                    partition = funding.partitionId,
                    epoch = funding.grantEpoch,
                    provider = "openai",
                    displayAlias = funding.workspaceAlias.ifBlank { "Codex 官方登录" },
                )
            }
            else -> error("INVALID_CODEX_SOURCE:${funding.kindId}")
        }

        fun resolveOrNull(funding: FundingRef?): CodexSource? =
            funding?.let { runCatching { resolve(it) }.getOrNull() }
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
