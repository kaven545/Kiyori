package com.kiyori.antigravityruntime

/** Account mutations and catalog probes stay exclusive. Only one official usage query
 * may overlap a turn, including a parked ACP wire. It never opens a second chat. */
internal object AntigravityCoordinator {
    enum class LeaseKind {
        ACCOUNT_OPERATION,
        CATALOG_PROBE,
        TURN_SESSION,
        QUOTA_READ,
    }

    data class ActiveLease(
        val id: String,
        val kind: LeaseKind,
    )

    sealed interface TurnAdmission {
        class Granted(val lease: ActiveLease, val identity: AntigravityIdentityState) : TurnAdmission
        class Rejected(val code: String) : TurnAdmission
    }

    private val lock = Any()
    private var current: ActiveLease? = null
    private var quota: ActiveLease? = null

    fun tryAcquire(id: String, kind: LeaseKind): ActiveLease? = synchronized(lock) {
        if (kind == LeaseKind.QUOTA_READ) {
            if (quota != null || (current != null && current?.kind != LeaseKind.TURN_SESSION)) return@synchronized null
            return@synchronized ActiveLease(id, kind).also { quota = it }
        }
        if (current != null || (quota != null && kind != LeaseKind.TURN_SESSION)) return@synchronized null
        ActiveLease(id = id, kind = kind).also { current = it }
    }

    // 文件读取不持有协调器的监视器。账户操作和目录探测由回合租约排除，额度仍可并行。
    fun acquireVerifiedTurn(
        store: AntigravityIdentityStore,
        id: String,
        expectedRegistrationId: String,
        expectedGrantEpoch: Long,
    ): TurnAdmission {
        val lease = tryAcquire(id, LeaseKind.TURN_SESSION)
            ?: return TurnAdmission.Rejected("RUNTIME_BUSY")
        var handedOff = false
        try {
            val identity = try {
                store.read()
            } catch (_: Exception) {
                return TurnAdmission.Rejected("IDENTITY_UNAVAILABLE")
            }
            if (!identity.signedInVerified || identity.grantEpoch <= 0L) {
                return TurnAdmission.Rejected("AUTH_REQUIRED")
            }
            if (identity.registrationId != expectedRegistrationId || identity.grantEpoch != expectedGrantEpoch) {
                return TurnAdmission.Rejected("IDENTITY_EPOCH_MISMATCH")
            }
            return TurnAdmission.Granted(lease, identity).also { handedOff = true }
        } finally {
            if (!handedOff) release(lease)
        }
    }

    fun release(lease: ActiveLease): Boolean = synchronized(lock) {
        if (quota === lease) {
            quota = null
            true
        } else if (current === lease) {
            current = null
            true
        } else {
            false
        }
    }

    fun currentLease(): ActiveLease? = synchronized(lock) { current ?: quota }
}
