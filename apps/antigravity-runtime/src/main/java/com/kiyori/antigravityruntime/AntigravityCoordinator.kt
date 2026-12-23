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
