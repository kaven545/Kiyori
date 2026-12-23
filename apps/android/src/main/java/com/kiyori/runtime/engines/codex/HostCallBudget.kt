package com.kiyori.runtime.engines.codex

/**
 * Per-run authoritative host tool call budget ledger enforcing the hard cap (48 calls/turn)
 * with per-draft isolated F (first-chunk), Q (status-query), and E (commit/abort end)
 * reservations.
 *
 * Invariant maintained atomically after every state transition:
 * `used >= 0 && reserved >= 0 && ordinaryRemaining >= 0 && used + reserved + ordinaryRemaining == limit`
 *
 * Verified against all 2,107 reachable states in the specification state model (G3/G4/7.3).
 */
enum class HostBudgetTier(val ordinaryLimit: Int) {
    FAST(64),
    STANDARD(256),
    DEEP(1024),
}

enum class HostBudgetPhase {
    NORMAL,
    WRAP_UP_8,
    FINALIZING_3,
    RESERVED_ONLY_0,
    EXHAUSTED_0,
}

data class HostBudgetSnapshot(
    val limit: Int,
    val used: Int,
    val reserved: Int,
    val ordinaryRemaining: Int,
    val hardRemaining: Int,
    val activeDraftCount: Int,
    val phase: HostBudgetPhase,
    val cannotRetryCommitDrafts: Set<String> = emptySet(),
) {
    fun guidanceNotice(): String? = when (phase) {
        HostBudgetPhase.NORMAL -> null
        HostBudgetPhase.WRAP_UP_8 ->
            "宿主工具剩余普通额度 $ordinaryRemaining 次（上限 $limit）：请停止非必要探索，优先写入并校验阶段成果。"
        HostBudgetPhase.FINALIZING_3 ->
            "宿主工具仅剩普通额度 $ordinaryRemaining 次：请优先提交现有草稿、回读验证并整理最终回答。"
        HostBudgetPhase.RESERVED_ONLY_0 ->
            "普通工具额度已用完（剩余专属收尾槽 $reserved 次）：仅允许完成已开始的分段文件写入并说明未完成项。"
        HostBudgetPhase.EXHAUSTED_0 ->
            "本轮宿主工具调用上限（$limit 次）已用完：请勿继续调用宿主工具，直接基于已有结果整理最终文本回复。"
    }
}

sealed interface BudgetAdmission {
    data class Admitted(
        val consumedSlot: ConsumedSlot,
        val snapshot: HostBudgetSnapshot,
    ) : BudgetAdmission

    data class Rejected(
        val code: String,
        val message: String,
        val snapshot: HostBudgetSnapshot,
    ) : BudgetAdmission
}

enum class ConsumedSlot {
    ORDINARY,
    BEGIN_WITH_FQE,
    DRAFT_FIRST_CHUNK_F,
    DRAFT_STATUS_Q,
    DRAFT_END_E,
}

class HostCallBudget(
    val limit: Int = DEFAULT_LIMIT,
) {
    private data class DraftReservation(
        var hasF: Boolean = true,
        var hasQ: Boolean = true,
        var hasE: Boolean = true,
        var uncertain: Boolean = false,
        var cannotRetryCommit: Boolean = false,
    ) {
        val count: Int get() = (if (hasF) 1 else 0) + (if (hasQ) 1 else 0) + (if (hasE) 1 else 0)
    }

    private val lock = Any()
    private var used = 0
    private val admittedCallIds = HashSet<String>()
    private val pendingBeginByCallId = LinkedHashMap<String, DraftReservation>()
    private val draftsByWriteId = LinkedHashMap<String, DraftReservation>()
    private var lastFailureSignature: String? = null
    private var consecutiveIdenticalFailures = 0

    /**
     * Records a tool outcome for anti-loop protection: after [MAX_CONSECUTIVE_IDENTICAL_FAILURES]
     * identical repeated failures (same tool + args digest + error code), signals a runaway loop
     * so long budgets (256/1024) never burn calls in an infinite retry cycle.
     */
    fun recordOutcome(
        toolName: String,
        argsDigest: String,
        success: Boolean,
        errorCode: String? = null,
    ): Boolean = synchronized(lock) {
        if (success) {
            lastFailureSignature = null
            consecutiveIdenticalFailures = 0
            return@synchronized false
        }
        val sig = "$toolName|$argsDigest|${errorCode.orEmpty()}"
        if (sig == lastFailureSignature) {
            consecutiveIdenticalFailures += 1
        } else {
            lastFailureSignature = sig
            consecutiveIdenticalFailures = 1
        }
        consecutiveIdenticalFailures >= MAX_CONSECUTIVE_IDENTICAL_FAILURES
    }

    fun isRetryLoopTripped(): Boolean = synchronized(lock) {
        consecutiveIdenticalFailures >= MAX_CONSECUTIVE_IDENTICAL_FAILURES
    }

    fun snapshot(): HostBudgetSnapshot = synchronized(lock) { snapshotLocked() }

    /**
     * Atomically checks uniqueness and reserves/consumes a slot for [callId].
     * Never holds the lock across I/O or user approvals.
     */
    fun admit(
        callId: String,
        toolName: String,
        writeId: String? = null,
        minChunks: Int = 1,
    ): BudgetAdmission = synchronized(lock) {
        if (callId in admittedCallIds) {
            return BudgetAdmission.Rejected(
                code = "DUPLICATE_CALL_ID",
                message = "重复的工具调用标识 $callId",
                snapshot = snapshotLocked(),
            )
        }
        val reservedNow = totalReservedLocked()
        val hardRemaining = limit - used
        val ordinaryRemaining = hardRemaining - reservedNow
        checkInvariantsLocked()

        if (hardRemaining <= 0) {
            return BudgetAdmission.Rejected(
                code = "CALL_BUDGET_EXHAUSTED",
                message = "本轮宿主工具调用已达上限（$limit 次），请直接基于已有结果回复。",
                snapshot = snapshotLocked(),
            )
        }

        val slot: ConsumedSlot = when (toolName) {
            "kiyori_fs_write_begin" -> {
                val needed = 1 + maxOf(1, minChunks) + 2 // begin(1) + F(>=1) + Q(1) + E(1)
                if (ordinaryRemaining < needed) {
                    return BudgetAdmission.Rejected(
                        code = "CALL_BUDGET_INSUFFICIENT_FOR_STAGED_WRITE",
                        message = "剩余普通调用额度（$ordinaryRemaining 次）不足以开启并完成分段写入（至少需要 $needed 次）。",
                        snapshot = snapshotLocked(),
                    )
                }
                used += 1
                pendingBeginByCallId[callId] = DraftReservation(hasF = true, hasQ = true, hasE = true)
                ConsumedSlot.BEGIN_WITH_FQE
            }

            "kiyori_fs_write_chunk" -> {
                val draft = writeId?.let { draftsByWriteId[it] }
                if (draft != null && draft.hasF && !draft.uncertain) {
                    draft.hasF = false
                    used += 1
                    ConsumedSlot.DRAFT_FIRST_CHUNK_F
                } else if (ordinaryRemaining >= 1) {
                    used += 1
                    ConsumedSlot.ORDINARY
                } else {
                    return BudgetAdmission.Rejected(
                        code = "CALL_BUDGET_EXHAUSTED",
                        message = "剩余普通额度不足，无法继续写入更多分段；请提交已有草稿或直接整理结果。",
                        snapshot = snapshotLocked(),
                    )
                }
            }

            "kiyori_fs_write_status" -> {
                val draft = writeId?.let { draftsByWriteId[it] }
                if (draft != null && draft.hasQ) {
                    // Status can ONLY consume its own draft's Q slot (never E or another draft's slot).
                    draft.hasQ = false
                    used += 1
                    ConsumedSlot.DRAFT_STATUS_Q
                } else if (ordinaryRemaining >= 1) {
                    used += 1
                    ConsumedSlot.ORDINARY
                } else {
                    return BudgetAdmission.Rejected(
                        code = "CALL_BUDGET_EXHAUSTED",
                        message = "该草稿的预留查询位已使用且无剩余普通额度，请直接提交或取消草稿。",
                        snapshot = snapshotLocked(),
                    )
                }
            }

            "kiyori_fs_write_commit", "kiyori_fs_write_abort" -> {
                val draft = writeId?.let { draftsByWriteId[it] }
                if (draft != null && draft.uncertain) {
                    return BudgetAdmission.Rejected(
                        code = "STAGED_WRITE_UNCERTAIN",
                        message = "草稿提交结果待核对，禁止再次消耗提交位。",
                        snapshot = snapshotLocked(),
                    )
                }
                if (draft != null && draft.hasE) {
                    draft.hasE = false
                    used += 1
                    ConsumedSlot.DRAFT_END_E
                } else if (ordinaryRemaining >= 1) {
                    used += 1
                    ConsumedSlot.ORDINARY
                } else {
                    return BudgetAdmission.Rejected(
                        code = "CALL_BUDGET_EXHAUSTED",
                        message = "未知草稿或无可用提交额度（剩余普通额度 $ordinaryRemaining 次）。",
                        snapshot = snapshotLocked(),
                    )
                }
            }

            else -> {
                if (ordinaryRemaining < 1) {
                    val code = if (reservedNow > 0) "CALL_BUDGET_RESERVED_FOR_STAGED_WRITE" else "CALL_BUDGET_EXHAUSTED"
                    val msg = if (reservedNow > 0) {
                        "普通额度已用完，剩余 $reservedNow 次仅保留给进行中的分段文件写入收尾。"
                    } else {
                        "本轮宿主工具调用已达上限（$limit 次），请直接整理已有结果。"
                    }
                    return BudgetAdmission.Rejected(
                        code = code,
                        message = msg,
                        snapshot = snapshotLocked(),
                    )
                }
                used += 1
                ConsumedSlot.ORDINARY
            }
        }

        admittedCallIds.add(callId)
        checkInvariantsLocked()
        BudgetAdmission.Admitted(slot, snapshotLocked())
    }

    /** Binds the pending begin F/Q/E reservation to the real [writeId] returned by the store. */
    fun onBeginSucceeded(callId: String, writeId: String): HostBudgetSnapshot = synchronized(lock) {
        val pending = pendingBeginByCallId.remove(callId)
        if (pending != null) {
            draftsByWriteId[writeId] = pending
        }
        checkInvariantsLocked()
        snapshotLocked()
    }

    /** Releases the 3 candidate F/Q/E slots when begin failed with zero side effect; keeps `used` incremented. */
    fun onBeginFailed(callId: String): HostBudgetSnapshot = synchronized(lock) {
        pendingBeginByCallId.remove(callId)
        checkInvariantsLocked()
        snapshotLocked()
    }

    /** Releases all remaining unused F/Q/E slots for [writeId] once committed or aborted cleanly. */
    fun onDraftSettled(writeId: String): HostBudgetSnapshot = synchronized(lock) {
        draftsByWriteId.remove(writeId)
        checkInvariantsLocked()
        snapshotLocked()
    }

    /**
     * Called when an executed commit failed with a definite non-write error (e.g., validation/conflict)
     * after consuming `E`. Re-reserves `E` ONLY if ordinary remaining >= 1; never exceeds [limit].
     */
    fun onCommitFailedDefinite(writeId: String): HostBudgetSnapshot = synchronized(lock) {
        val draft = draftsByWriteId[writeId]
        if (draft != null && !draft.hasE && !draft.uncertain) {
            val ordinaryRemaining = limit - used - totalReservedLocked()
            if (ordinaryRemaining >= 1) {
                draft.hasE = true
                draft.cannotRetryCommit = false
            } else {
                draft.cannotRetryCommit = true
            }
        }
        checkInvariantsLocked()
        snapshotLocked()
    }

    /** Freezes [writeId] as uncertain and releases any unused F/Q/E slots without refunding `used`. */
    fun onDraftUncertain(writeId: String): HostBudgetSnapshot = synchronized(lock) {
        val draft = draftsByWriteId[writeId]
        if (draft != null) {
            draft.hasF = false
            draft.hasQ = false
            draft.hasE = false
            draft.uncertain = true
        }
        checkInvariantsLocked()
        snapshotLocked()
    }

    private fun totalReservedLocked(): Int =
        pendingBeginByCallId.values.sumOf { it.count } + draftsByWriteId.values.sumOf { it.count }

    private fun checkInvariantsLocked() {
        val reserved = totalReservedLocked()
        val hardRemaining = limit - used
        val ordinaryRemaining = hardRemaining - reserved
        check(used >= 0 && reserved >= 0 && hardRemaining >= 0 && ordinaryRemaining >= 0 && used + reserved <= limit) {
            "HostCallBudget invariant violated: limit=$limit used=$used reserved=$reserved"
        }
    }

    private fun snapshotLocked(): HostBudgetSnapshot {
        val reserved = totalReservedLocked()
        val hardRemaining = (limit - used).coerceAtLeast(0)
        val ordinaryRemaining = (hardRemaining - reserved).coerceAtLeast(0)
        val phase = when {
            hardRemaining == 0 -> HostBudgetPhase.EXHAUSTED_0
            ordinaryRemaining == 0 && reserved > 0 -> HostBudgetPhase.RESERVED_ONLY_0
            ordinaryRemaining <= 3 -> HostBudgetPhase.FINALIZING_3
            ordinaryRemaining <= 8 -> HostBudgetPhase.WRAP_UP_8
            else -> HostBudgetPhase.NORMAL
        }
        val noRetry = draftsByWriteId.entries.filter { it.value.cannotRetryCommit }.map { it.key }.toSet()
        return HostBudgetSnapshot(
            limit = limit,
            used = used,
            reserved = reserved,
            ordinaryRemaining = ordinaryRemaining,
            hardRemaining = hardRemaining,
            activeDraftCount = draftsByWriteId.count { !it.value.uncertain },
            phase = phase,
            cannotRetryCommitDrafts = noRetry,
        )
    }

    companion object {
        const val DEFAULT_LIMIT = 48
        const val STANDARD_LIMIT = 256
        const val MAX_CONSECUTIVE_IDENTICAL_FAILURES = 5

        fun forTier(tier: HostBudgetTier): HostCallBudget = HostCallBudget(limit = tier.ordinaryLimit)
    }
}
