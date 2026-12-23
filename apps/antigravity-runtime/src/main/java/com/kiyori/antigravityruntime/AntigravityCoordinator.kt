package com.kiyori.antigravityruntime

/**
 * Single process-wide exclusive lease coordinator shared by [AntigravityService] (account ops)
 * and [AntigravitySessionService] (catalog probes and live ACP turns).
 *
 * Guarantees at most ONE CLI operation accesses the companion's official HOME at any moment.
 */
internal object AntigravityCoordinator {
    enum class LeaseKind {
        ACCOUNT_OPERATION,
        CATALOG_PROBE,
        TURN_SESSION,
    }

    data class ActiveLease(
        val id: String,
        val kind: LeaseKind,
    )

    private val lock = Any()
    private var current: ActiveLease? = null

    fun tryAcquire(id: String, kind: LeaseKind): ActiveLease? = synchronized(lock) {
        if (current != null) return@synchronized null
        ActiveLease(id = id, kind = kind).also { current = it }
    }

    fun release(lease: ActiveLease): Boolean = synchronized(lock) {
        if (current === lease) {
            current = null
            true
        } else {
            false
        }
    }

    fun currentLease(): ActiveLease? = synchronized(lock) { current }
}
