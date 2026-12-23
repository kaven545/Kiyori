package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EntryOrigin
import com.kiyori.capability.engines.ExecutionRoute
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeRegistration
import com.kiyori.platform.services.core.FrozenComposerSubmission

/**
 * Target descriptor for per-engine run reconciliation routed through [RegisteredRouteHandler].
 */
data class RecoveryTarget(
    val chatId: String,
    val runId: RunId,
)

/**
 * Single registration-driven route & recovery handler per [EngineId] (Chapter 02.3 & 02.4).
 * Replaces scattered `when (engine)` dispatch across [ConversationRouteResolver] and [EngineAssembly]
 * and ensures unknown or unregistered `(engine, funding, origin)` combinations fail closed.
 */
interface RegisteredRouteHandler {
    val engine: EngineId
    val registration: RuntimeRegistration

    fun supports(origin: EntryOrigin, funding: FundingRef): Boolean =
        registration.supports(origin, funding)

    suspend fun prepare(input: FrozenComposerSubmission): ExecutionRoute

    suspend fun reconcile(target: RecoveryTarget): ReconcileResult? = null
}

/**
 * Immutable registry of [RegisteredRouteHandler] entries with conflict quarantine:
 * duplicate engine IDs are disabled (never last-write-wins) and recorded for diagnostics (B01-01).
 */
class RouteHandlerRegistry {
    private val handlers = LinkedHashMap<EngineId, RegisteredRouteHandler>()
    private val conflictedIds = LinkedHashSet<EngineId>()
    private val conflictMessages = mutableListOf<String>()

    @Synchronized
    fun register(handler: RegisteredRouteHandler, throwOnConflict: Boolean = true): Boolean {
        val id = handler.engine
        if (id in conflictedIds || id in handlers) {
            handlers.remove(id)
            conflictedIds.add(id)
            val msg = "DUPLICATE_ROUTE_HANDLER:${id.value}"
            conflictMessages.add(msg)
            if (throwOnConflict) {
                throw IllegalArgumentException(msg)
            }
            return false
        }
        handlers[id] = handler
        return true
    }

    @Synchronized
    fun get(engineId: EngineId): RegisteredRouteHandler? =
        if (engineId in conflictedIds) null else handlers[engineId]

    @Synchronized
    fun isConflicted(engineId: EngineId): Boolean = engineId in conflictedIds

    @Synchronized
    fun conflicts(): List<String> = conflictMessages.toList()

    @Synchronized
    fun allRegistrations(): List<RuntimeRegistration> =
        handlers.values.map { it.registration }
}
