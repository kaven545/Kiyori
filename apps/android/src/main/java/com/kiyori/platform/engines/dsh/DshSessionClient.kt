package com.kiyori.platform.engines.dsh

import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.accounts.deepseek.DshSessionTransport
import org.json.JSONObject

data class DshSessionCreated(
    val sessionId: String,
    val initialSeq: Long,
)

data class DshRawEvent(
    val seq: Long,
    val type: String,
    val sessionId: String,
    val payload: JSONObject,
)

data class DshWatchPage(
    val subscribed: Boolean,
    val nextSeq: Long,
    val events: List<DshRawEvent>,
    val terminalReached: Boolean,
    val surfaceOp: DshSurfaceOp = DshSurfaceOp.APPEND,
    val gapRange: LongRange? = null,
)

data class DshPromptAck(
    val accepted: Boolean,
    val turnId: String?,
)

/**
 * Scoped session protocol client over a verified local DSH Host pairing.
 *
 * Delegates strictly to [DshGatewayTransport] and [DshJournalCodec]:
 * - No silent fallback from `session/follow` to `session/events`
 * - No synthetic `seq` fabrication
 * - No implicit `accepted = true` defaults
 */
class DshSessionClient(
    private val transportProvider: () -> DshSessionTransport?,
    val gateway: DshGatewayTransport = DshGatewayTransport(transportProvider),
) {
    val hostEpoch: Long
        get() = gateway.hostEpoch

    suspend fun probeCapability(): DshSessionCapabilityProbe = gateway.probeCapability()

    suspend fun fetchModelsCatalog(): Result<List<DshModelCatalogEntry>> = gateway.fetchModelsCatalog()

    suspend fun createSession(
        workspaceId: String? = null,
        cwd: String? = null,
    ): Result<DshSessionCreated> = gateway.createSession(workspaceId = workspaceId, cwd = cwd)

    suspend fun selectModel(sessionId: String, modelId: String): Result<DshSelectModelResult> =
        gateway.selectModel(sessionId = sessionId, modelId = modelId)

    suspend fun verifySessionExists(sessionId: String): Result<Long> = gateway.verifySessionExists(sessionId)

    suspend fun followEvents(
        sessionId: String,
        sinceSeq: Long,
        timeoutMs: Long = 10_000L,
    ): Result<DshWatchPage> = gateway.followSession(sessionId, sinceSeq, timeoutMs).map { snap ->
        DshWatchPage(
            subscribed = snap.subscribed,
            nextSeq = snap.nextSeq,
            events = snap.events,
            terminalReached = snap.terminalReached,
            surfaceOp = snap.surfaceOp,
            gapRange = snap.gapRange,
        )
    }

    suspend fun backfillEvents(
        sessionId: String,
        fromSeq: Long,
        toSeq: Long,
    ): Result<DshWatchPage> = gateway.backfillEvents(sessionId, fromSeq, toSeq).map { snap ->
        DshWatchPage(
            subscribed = snap.subscribed,
            nextSeq = snap.nextSeq,
            events = snap.events,
            terminalReached = snap.terminalReached,
            surfaceOp = snap.surfaceOp,
            gapRange = snap.gapRange,
        )
    }

    suspend fun submitPrompt(
        sessionId: String,
        requestId: String,
        promptText: String,
        mode: String = "queue",
    ): Result<DshPromptAck> = gateway.submitPrompt(
        sessionId = sessionId,
        requestId = requestId,
        promptText = promptText,
        mode = mode,
    )

    suspend fun cancelSession(sessionId: String): Result<Boolean> = gateway.cancelSession(sessionId)

    suspend fun respondApproval(
        sessionId: String,
        eventId: String,
        decision: String,
    ): Result<Unit> = gateway.respondApproval(sessionId = sessionId, eventId = eventId, decision = decision)
}
