package com.kiyori.runtime.api.chat.llmprovider



/**
 * Owns the cancellable handles of every active provider stream generation.
 *
 * Provider streams are eagerly collected outside the message collector Job. A cancelled upstream
 * can therefore finish after the next turn has started. Every bind and clear operation is scoped to
 * a session so that a stale upstream cannot cancel, clear, or inherit the cancellation state of a
 * newer request.
 *
 * One cached AIService can serve several concurrent requests when maxConcurrentRequests > 1, so
 * sessions are isolated from each other: starting a request must not cancel another live request.
 * cancelActive() cancels every currently active generation of this service; a single-session stream
 * keeps the original stop semantics because it is the only active generation.
 */
internal class ProviderStreamSessionGate {
    internal class Session internal constructor(
        val generation: Long,
    ) {
        @Volatile
        internal var cancelled: Boolean = false

        @Volatile
        internal var closed: Boolean = false
    }

    private data class BoundHandle(
        val session: Session,
        val owner: Any,
        val cancel: () -> Unit,
    )

    private val lock = Any()
    private var nextGeneration = 0L
    private val activeSessions = linkedSetOf<Session>()
    private val activeCalls = mutableMapOf<Session, BoundHandle>()
    private val activeResponses = mutableMapOf<Session, BoundHandle>()

    fun begin(): Session {
        val session: Session
        synchronized(lock) {
            session = Session(generation = ++nextGeneration)
            activeSessions.add(session)
        }
        return session
    }

    fun bindCall(session: Session, owner: Any, cancel: () -> Unit) {
        bind(session, owner, cancel, isResponse = false)
    }

    fun bindResponse(session: Session, owner: Any, cancel: () -> Unit) {
        bind(session, owner, cancel, isResponse = true)
    }

    fun clearCall(session: Session, owner: Any) {
        clear(session, owner, isResponse = false)
    }

    fun clearResponse(session: Session, owner: Any) {
        clear(session, owner, isResponse = true)
    }

    fun isCancelled(session: Session): Boolean = session.cancelled

    fun cancelActive(): Boolean {
        val handles: List<BoundHandle>
        synchronized(lock) {
            val sessionsToCancel = activeSessions.filter { !it.cancelled }
            val pendingHandles = (activeResponses.values + activeCalls.values)
            if (sessionsToCancel.isEmpty() && pendingHandles.isEmpty()) {
                return false
            }
            sessionsToCancel.forEach { session -> session.cancelled = true }
            handles = pendingHandles.toList()
            activeResponses.clear()
            activeCalls.clear()
        }
        handles.forEach { handle -> runCatching(handle.cancel) }
        return true
    }

    fun complete(session: Session) {
        synchronized(lock) {
            session.closed = true
            activeSessions.remove(session)
            activeCalls.remove(session)
            activeResponses.remove(session)
        }
    }

    private fun bind(
        session: Session,
        owner: Any,
        cancel: () -> Unit,
        isResponse: Boolean,
    ) {
        val replaced: BoundHandle?
        val accepted: Boolean
        synchronized(lock) {
            accepted = activeSessions.contains(session) && !session.cancelled && !session.closed
            if (!accepted) {
                replaced = null
            } else {
                val binding = BoundHandle(session, owner, cancel)
                if (isResponse) {
                    replaced = activeResponses.put(session, binding)
                } else {
                    replaced = activeCalls.put(session, binding)
                }
            }
        }
        if (!accepted) {
            runCatching(cancel)
        } else {
            replaced?.let { handle -> runCatching(handle.cancel) }
        }
    }

    private fun clear(session: Session, owner: Any, isResponse: Boolean) {
        synchronized(lock) {
            val handles = if (isResponse) activeResponses else activeCalls
            val binding = handles[session]
            if (binding?.session !== session || binding.owner !== owner) return
            handles.remove(session)
        }
    }
}
