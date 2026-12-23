package com.kiyori.data.engines

import com.kiyori.capability.engines.ChoiceCommitResult
import com.kiyori.capability.engines.ChoiceConsentToken
import com.kiyori.capability.engines.ChoiceImpact
import com.kiyori.capability.engines.ChoiceKey
import com.kiyori.capability.engines.CommitChoice
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRow
import com.kiyori.capability.engines.ModelRowStatus
import com.kiyori.capability.engines.NextAction
import com.kiyori.capability.engines.VersionStamp
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Snapshot of a conversation's live selection owner read before previewing or committing a choice.
 */
data class LiveChoiceOwnerState(
    val chatId: String,
    val currentRevision: Long,
    val bindingRevision: Long?,
    val hasHistory: Boolean,
    val isBound: Boolean,
    val isRunning: Boolean,
    val currentKey: ChoiceKey?,
    val currentEffort: String?,
    val currentServiceTier: String?,
    val confirmedFundingScopes: Set<String>, // e.g. "chatgpt_plan:cg1:epoch2"
    val safeSummary: String = "",
) {
    fun matches(expected: VersionStamp): Boolean {
        if (expected.choice != currentRevision) return false
        if (expected.binding != null && expected.binding != bindingRevision) return false
        return true
    }
}

/**
 * Storage port implemented by [EngineBindingRepository] / [LocalEngineLinkStore] or test doubles.
 */
interface ChoiceStoragePort {
    suspend fun readOwnerState(chatId: String): LiveChoiceOwnerState
    suspend fun resolveRow(key: ChoiceKey): ModelRow?
    suspend fun compareAndSetChoice(
        chatId: String,
        expectedRevision: Long,
        row: ModelRow,
        effort: String?,
        serviceTier: String?,
        fundingConfirmed: Boolean,
    ): Long?
}

/**
 * Serialized, CAS-protected conversation choice writer (Chapter 03.4 / B02-06..B02-09).
 *
 * Guarantees:
 * - Read-only [preview] NEVER acquires persistence locks or mutates storage.
 * - [commit] serializes per `chatId`, deduplicates double-clicks via `operationId`, checks
 *   [VersionStamp] CAS against live storage, re-evaluates [preview] after consent return,
 *   and validates single-use [ChoiceConsentToken]s.
 * - Supports temporary `draftId` entries before a chat is persisted to Room; promotes atomically
 *   via [promoteDraftToChat] on chat creation success and preserves draft on failure (B02-06).
 */
class ConversationChoiceWriter(
    private val storage: ChoiceStoragePort,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val consentTtlMillis: Long = 180_000L,
) {
    private val chatMutexes = ConcurrentHashMap<String, Mutex>()
    private val committedOps = ConcurrentHashMap<String, ChoiceCommitResult>()
    private val pendingTokens = ConcurrentHashMap<String, ChoiceConsentToken>()
    private val draftSelections = ConcurrentHashMap<String, Pair<ChoiceKey, String?>>()

    private fun mutexFor(chatId: String): Mutex =
        chatMutexes.computeIfAbsent(chatId) { Mutex() }

    /**
     * Pure read-only impact preview. Safe to call during UI browsing with zero writes.
     */
    fun preview(
        live: LiveChoiceOwnerState,
        row: ModelRow,
        requestedEffort: String?,
        requestedServiceTier: String? = null,
    ): ChoiceImpact {
        if (row.status == ModelRowStatus.CORRUPTED || row.status == ModelRowStatus.NEEDS_REPAIR || row.status == ModelRowStatus.UNAVAILABLE) {
            return ChoiceImpact.Blocked(
                reasonCode = row.status.name,
                message = row.unavailableReason ?: "当前模型暂不可用，请检查配置或重新授权。",
                action = row.remediationAction ?: NextAction.REVIEW_SELECTION,
            )
        }
        if (requestedEffort != null && row.supportedEfforts.isNotEmpty() && requestedEffort !in row.supportedEfforts) {
            return ChoiceImpact.Blocked(
                reasonCode = "EFFORT_UNSUPPORTED",
                message = "该模型不支持所选推理强度。",
                action = NextAction.SELECT_MODEL,
            )
        }

        val sameRow = live.currentKey?.stableId == row.rowKey.stableId
        if (sameRow && requestedEffort == live.currentEffort &&
            (requestedServiceTier == null || requestedServiceTier == live.currentServiceTier)
        ) {
            return ChoiceImpact.AlreadySelected
        }

        val currentEngine = live.currentKey?.engine ?: EngineId.KIYORI
        val crossEngine = currentEngine != row.rowKey.engine
        val crossFunding = live.currentKey != null &&
            (live.currentKey.fundingKind != row.rowKey.fundingKind || live.currentKey.ownerRef != row.rowKey.ownerRef)

        // Bound or history-bearing chats switching engine or incompatible funding require explicit branch (Chapter 03.5).
        if (row.status == ModelRowStatus.BRANCH_REQUIRED ||
            ((live.isBound || live.hasHistory) && (crossEngine || (live.isBound && crossFunding))) ||
            (live.isRunning && (crossEngine || crossFunding))
        ) {
            return ChoiceImpact.BranchRequired(
                title = "另开对话分支",
                body = "只带入当前草稿，原对话保持不变。历史、附件、权限及原线程不会自动带入。",
                fromEngine = currentEngine,
                toEngine = row.rowKey.engine,
                targetModelLabel = row.title,
                targetSourceLabel = row.subtitle,
                keepsDraftOnly = true,
            )
        }

        // First time selecting an account-backed billing source (ChatGPT Plan / Codex Official / Host) requires consent.
        val scopeKey = "${row.rowKey.fundingKind}:${row.rowKey.ownerRef}"
        val needsBillingConsent = row.rowKey.fundingKind != "existing_config" &&
            scopeKey !in live.confirmedFundingScopes
        if (needsBillingConsent || row.status == ModelRowStatus.NEEDS_CONSENT) {
            val now = clockMillis()
            val token = ChoiceConsentToken(
                tokenId = "consent_${UUID.randomUUID()}",
                chatId = live.chatId,
                fromKey = live.currentKey,
                toKey = row.rowKey,
                fundingKind = row.rowKey.fundingKind,
                expectedChoiceRev = live.currentRevision,
                issuedAtMillis = now,
                expiresAtMillis = now + consentTtlMillis,
            )
            pendingTokens[token.tokenId] = token
            return ChoiceImpact.RequiresConsent(
                title = "确认使用来源",
                body = "本轮将使用所选来源及对应额度。此操作不会修改新对话默认设置。",
                billingScope = row.costNotice ?: row.subtitle,
                targetModelLabel = row.title,
                token = token,
            )
        }

        return ChoiceImpact.Allowed
    }

    /**
     * Serialized CAS commit for a conversation's next-turn choice.
     */
    suspend fun commit(cmd: CommitChoice): ChoiceCommitResult = mutexFor(cmd.chatId).withLock {
        committedOps[cmd.operationId]?.let { return@withLock it }

        val live = storage.readOwnerState(cmd.chatId)
        if (!live.matches(cmd.expected)) {
            return@withLock ChoiceCommitResult.StaleVersion(
                currentRevision = live.currentRevision,
                safeSummary = live.safeSummary.ifBlank { "模型选择已变化，请重新确认" },
            )
        }

        val row = storage.resolveRow(cmd.key)
            ?: return@withLock ChoiceCommitResult.MissingModel(cmd.key)

        when (val impact = preview(live, row, cmd.effort, cmd.serviceTier)) {
            ChoiceImpact.AlreadySelected -> {
                ChoiceCommitResult.NoOpAlreadySelected
            }

            is ChoiceImpact.Blocked -> {
                ChoiceCommitResult.Blocked(impact)
            }

            is ChoiceImpact.BranchRequired -> {
                ChoiceCommitResult.NeedsBranch(impact)
            }

            is ChoiceImpact.RequiresConsent -> {
                val tokenRef = cmd.confirmationRef
                val storedToken = tokenRef?.let { pendingTokens[it] }
                val now = clockMillis()
                if (storedToken == null || !storedToken.isValidFor(cmd.chatId, cmd.key, live.currentRevision, now)) {
                    ChoiceCommitResult.NeedsConsent(impact)
                } else {
                    // Single-use token: consume before CAS write
                    pendingTokens.remove(storedToken.tokenId)
                    executeCasWrite(cmd, live, row, fundingConfirmed = true)
                }
            }

            ChoiceImpact.Allowed -> {
                executeCasWrite(cmd, live, row, fundingConfirmed = row.rowKey.fundingKind != "existing_config")
            }
        }
    }

    private suspend fun executeCasWrite(
        cmd: CommitChoice,
        live: LiveChoiceOwnerState,
        row: ModelRow,
        fundingConfirmed: Boolean,
    ): ChoiceCommitResult {
        val newRev = storage.compareAndSetChoice(
            chatId = cmd.chatId,
            expectedRevision = live.currentRevision,
            row = row,
            effort = cmd.effort,
            serviceTier = cmd.serviceTier,
            fundingConfirmed = fundingConfirmed,
        )
        if (newRev == null) {
            val fresh = storage.readOwnerState(cmd.chatId)
            return ChoiceCommitResult.StaleVersion(
                currentRevision = fresh.currentRevision,
                safeSummary = fresh.safeSummary.ifBlank { "模型选择已变化，请重新确认" },
            )
        }
        val result = ChoiceCommitResult.Committed(
            newRevision = newRev,
            selectedKey = row.rowKey,
            effort = cmd.effort,
            serviceTier = cmd.serviceTier,
        )
        committedOps[cmd.operationId] = result
        return result
    }

    /** Invalidate all pending consent tokens for a chat when account/grant/root changes. */
    fun invalidatePendingConsentsForChat(chatId: String) {
        pendingTokens.entries.removeIf { it.value.chatId == chatId }
    }

    /** Invalidate ALL pending consent tokens (e.g., global account sign-out / epoch change). */
    fun invalidateAllPendingConsents() {
        pendingTokens.clear()
    }

    /** Holds uncommitted selection for a brand-new draft before Room creates a chatId (B02-06). */
    fun saveDraftSelection(draftId: String, key: ChoiceKey, effort: String?) {
        draftSelections[draftId] = key to effort
    }

    fun getDraftSelection(draftId: String): Pair<ChoiceKey, String?>? = draftSelections[draftId]

    /**
     * Atomically promotes a temporary draft selection to a newly created [chatId].
     * If persistence fails, retains the draft entry so user never loses their choice or text.
     */
    suspend fun promoteDraftToChat(
        draftId: String,
        chatId: String,
        operationId: String,
    ): ChoiceCommitResult? {
        val draft = draftSelections[draftId] ?: return null
        val live = storage.readOwnerState(chatId)
        val result = commit(
            CommitChoice(
                chatId = chatId,
                expected = VersionStamp(choice = live.currentRevision, binding = live.bindingRevision),
                key = draft.first,
                effort = draft.second,
                operationId = operationId,
            ),
        )
        if (result is ChoiceCommitResult.Committed || result is ChoiceCommitResult.NoOpAlreadySelected) {
            draftSelections.remove(draftId)
        }
        return result
    }
}
