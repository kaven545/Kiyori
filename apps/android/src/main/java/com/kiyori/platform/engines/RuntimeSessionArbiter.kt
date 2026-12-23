package com.kiyori.platform.engines

import com.kiyori.capability.engines.InstanceKey
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Priority lanes for acquiring a runtime instance's single active session capacity
 * (Chapter 07.3 / F14 / B09-04..B09-05).
 */
enum class SessionRequestPriority(val rank: Int) {
    /** Reconciling an existing uncertain run on a bound chat before admitting new turns. */
    RECOVER_UNCERTAIN(0),
    /** Interactive foreground user turn (FIFO across chats, serial per chat). */
    FOREGROUND_TURN(1),
    /** Account login / logout / partition switch (waits for idle). */
    ACCOUNT_LIFECYCLE(2),
    /** Low-priority background catalog / quota / health probes (coalescable, never preempts). */
    LOW_PRIORITY_PROBE(3),
}

data class SessionLease(
    val leaseId: String,
    val instanceKey: InstanceKey,
    val ownerRef: String,
    val priority: SessionRequestPriority,
    val acquiredAtMillis: Long,
)

sealed interface LeaseAcquireOutcome {
    data class Acquired(val lease: SessionLease) : LeaseAcquireOutcome
    data class Rejected(val code: String, val safeMessage: String) : LeaseAcquireOutcome
}

/**
 * Per-instance runtime session capacity arbiter enforcing the real companion limit (`maxCapacity = 1`)
 * across ALL `open()` callers — turns, recovery, login, catalog, and quota refreshes (Chapter 07.3 / F14).
 *
 * Critical guarantees:
 * - At most `maxCapacity` (default 1) active lease per [InstanceKey] at any instant (`B09-04`).
 * - Control actions (`stop`, `approve`, `steer`) execute via [runOnControlChannel] directly against
 *   the active lease WITHOUT waiting behind the capacity queue — zero self-deadlock (`B09-05`).
 * - Stale/duplicate releases for an expired `leaseId` are ignored (cannot accidentally unlock a new owner).
 * - If a session fails to prove clean process exit on stop timeout (`markContaminated`), subsequent
 *   acquires are blocked with `SESSION_CONTAMINATED` until explicit recovery clears it (`B09-18`).
 */
class RuntimeSessionArbiter(
    private val maxCapacity: Int = 1,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxCapacity >= 1) { "maxCapacity must be >= 1" }
    }

    private data class Waiter(
        val id: Long,
        val ownerRef: String,
        val priority: SessionRequestPriority,
        val ready: CompletableDeferred<LeaseAcquireOutcome>,
    )

    private class InstanceState {
        val activeLeases = LinkedHashMap<String, SessionLease>()
        val waiters = mutableListOf<Waiter>()
        var contaminatedReason: String? = null
        val activeCount = AtomicInteger(0)
        val peakObservedActive = AtomicInteger(0)
    }

    private val mutex = Mutex()
    private val waiterSeq = AtomicLong(0L)
    private val instances = ConcurrentHashMap<InstanceKey, InstanceState>()

    private fun stateFor(key: InstanceKey): InstanceState =
        instances.computeIfAbsent(key) { InstanceState() }

    suspend fun acquire(
        instanceKey: InstanceKey,
        ownerRef: String,
        priority: SessionRequestPriority,
    ): LeaseAcquireOutcome {
        val waiter: Waiter
        mutex.withLock {
            val st = stateFor(instanceKey)
            val contaminated = st.contaminatedReason
            if (contaminated != null) {
                return LeaseAcquireOutcome.Rejected(
                    code = "SESSION_CONTAMINATED",
                    safeMessage = "上一会话停止结果未确认（$contaminated），禁止复用污染会话。",
                )
            }
            if (st.activeLeases.size < maxCapacity && st.waiters.isEmpty()) {
                val lease = grantLocked(st, instanceKey, ownerRef, priority)
                return LeaseAcquireOutcome.Acquired(lease)
            }
            waiter = Waiter(
                id = waiterSeq.incrementAndGet(),
                ownerRef = ownerRef,
                priority = priority,
                ready = CompletableDeferred(),
            )
            st.waiters.add(waiter)
            st.waiters.sortWith(compareBy<Waiter>({ it.priority.rank }, { it.id }))
        }

        return try {
            waiter.ready.await()
        } catch (t: Throwable) {
            // Cancelled while queued -> remove cleanly; if already granted in the race, release immediately!
            val grantedLease = mutex.withLock {
                val st = stateFor(instanceKey)
                st.waiters.remove(waiter)
                if (waiter.ready.isCompleted && !waiter.ready.isCancelled) {
                    (waiter.ready.getCompleted() as? LeaseAcquireOutcome.Acquired)?.lease
                } else {
                    null
                }
            }
            if (grantedLease != null) {
                release(grantedLease)
            }
            throw t
        }
    }

    /**
     * Releases [lease] strictly if it is still the active lease ID. Ignores late/duplicate releases.
     */
    suspend fun release(lease: SessionLease): Boolean = mutex.withLock {
        val st = stateFor(lease.instanceKey)
        val removed = st.activeLeases.remove(lease.leaseId) ?: return@withLock false
        st.activeCount.set(st.activeLeases.size)
        dispatchNextWaitersLocked(st, removed.instanceKey)
        true
    }

    /**
     * Executes an out-of-band control operation (`stop`, `approval`, `steer`) on the currently
     * held [lease] WITHOUT acquiring the capacity queue — prevents self-deadlock (B09-05).
     */
    suspend fun <T> runOnControlChannel(
        lease: SessionLease,
        block: suspend () -> T,
    ): Result<T> {
        val isActive = mutex.withLock {
            stateFor(lease.instanceKey).activeLeases.containsKey(lease.leaseId)
        }
        if (!isActive) {
            return Result.failure(IllegalStateException("CONTROL_LEASE_NOT_ACTIVE"))
        }
        return runCatching { block() }
    }

    /**
     * Marks an instance contaminated when stop timed out and process exit could not be verified (B09-18).
     * Rejects all pending waiters so no new turn can run on a potentially alive zombie process.
     */
    suspend fun markContaminated(instanceKey: InstanceKey, reason: String) = mutex.withLock {
        val st = stateFor(instanceKey)
        st.contaminatedReason = reason
        val pending = st.waiters.toList()
        st.waiters.clear()
        val rejection = LeaseAcquireOutcome.Rejected(
            code = "SESSION_CONTAMINATED",
            safeMessage = "上一会话停止超时且进程状态不明（$reason），已阻止后续任务。",
        )
        pending.forEach { it.ready.complete(rejection) }
    }

    /** Clears contamination ONLY after an explicit verified process teardown / restart. */
    suspend fun clearContaminationAfterVerifiedTeardown(instanceKey: InstanceKey) = mutex.withLock {
        val st = stateFor(instanceKey)
        st.contaminatedReason = null
    }

    suspend fun activeLeaseCount(instanceKey: InstanceKey): Int = mutex.withLock {
        stateFor(instanceKey).activeLeases.size
    }

    suspend fun peakObservedActive(instanceKey: InstanceKey): Int = mutex.withLock {
        stateFor(instanceKey).peakObservedActive.get()
    }

    private fun grantLocked(
        st: InstanceState,
        instanceKey: InstanceKey,
        ownerRef: String,
        priority: SessionRequestPriority,
    ): SessionLease {
        val lease = SessionLease(
            leaseId = "lease_${UUID.randomUUID().toString().take(12)}",
            instanceKey = instanceKey,
            ownerRef = ownerRef,
            priority = priority,
            acquiredAtMillis = clockMillis(),
        )
        st.activeLeases[lease.leaseId] = lease
        val nowActive = st.activeLeases.size
        st.activeCount.set(nowActive)
        st.peakObservedActive.accumulateAndGet(nowActive, ::maxOf)
        check(nowActive <= maxCapacity) { "RuntimeSessionArbiter exceeded maxCapacity=$maxCapacity" }
        return lease
    }

    private fun dispatchNextWaitersLocked(st: InstanceState, instanceKey: InstanceKey) {
        if (st.contaminatedReason != null) return
        while (st.activeLeases.size < maxCapacity && st.waiters.isNotEmpty()) {
            val next = st.waiters.removeAt(0)
            if (next.ready.isCancelled || next.ready.isCompleted) continue
            val lease = grantLocked(st, instanceKey, next.ownerRef, next.priority)
            val completed = next.ready.complete(LeaseAcquireOutcome.Acquired(lease))
            if (!completed) {
                st.activeLeases.remove(lease.leaseId)
                st.activeCount.set(st.activeLeases.size)
            }
        }
    }
}
