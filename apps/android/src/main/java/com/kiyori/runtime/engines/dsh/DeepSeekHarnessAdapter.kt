package com.kiyori.runtime.engines.dsh

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.BlockCode
import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.CapabilityStatus
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.DecideOutcome
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineDescriptor
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineEventSink
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.InterruptAckState
import com.kiyori.capability.engines.InterruptReceipt
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ProbeMode
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.engines.UserDecision
import com.kiyori.platform.engines.dsh.DshProtocolConflictException
import com.kiyori.platform.engines.dsh.DshSessionClient
import com.kiyori.platform.engines.dsh.DshSurfaceOp
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Production [EngineAdapter] for DeepSeek Harness (DSH) aligned to upstream DSH Web Host
 * (`models/catalog`, `session/create`, `session/selectModel`, `session/follow`, `session/prompt`,
 * `session/cancel`, `$events/result`).
 */
class DeepSeekHarnessAdapter(
    private val sessionClient: DshSessionClient,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : EngineAdapter {
    override val descriptor: EngineDescriptor = EngineDescriptor(
        id = EngineId.DEEPSEEK_HARNESS,
        runtimeId = RuntimeId.LOCAL_DSH_HOST,
        builtIn = false,
        productionVisible = true,
        supportsUninstall = false,
        defaultMaxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
    )

    private val pendingCancelByChat = ConcurrentHashMap<String, Boolean>()

    fun hasPendingCancel(chatId: String): Boolean = pendingCancelByChat[chatId] == true

    override suspend fun inspect(input: ProbeInput): CapabilitySnapshot {
        val now = clockMillis()
        val probe = sessionClient.probeCapability()
        val state = when {
            !probe.hostPaired -> RuntimeInstallState.NOT_INSTALLED
            !probe.accountSignedIn -> RuntimeInstallState.AUTH_REQUIRED
            !probe.sessionProtocolSupported -> RuntimeInstallState.INCOMPATIBLE_VERSION
            else -> RuntimeInstallState.READY
        }
        val ready = state == RuntimeInstallState.READY
        val source = if (input.mode == ProbeMode.LOCAL_SNAPSHOT) {
            EvidenceSource.STATIC_DECLARATION
        } else {
            EvidenceSource.LOCAL_RUNTIME_HANDSHAKE
        }
        fun cap(supported: Boolean, block: BlockCode? = null) = CapabilityEvidence(
            supported = supported && ready,
            source = source,
            observedAtMillis = now,
            blockReason = if (supported && ready) null else block,
            status = when {
                supported && ready -> CapabilityStatus.AVAILABLE
                !probe.hostPaired -> CapabilityStatus.UNSUPPORTED
                !probe.accountSignedIn -> CapabilityStatus.NEEDS_AUTH
                !probe.sessionProtocolSupported -> CapabilityStatus.UNSUPPORTED
                else -> CapabilityStatus.UNSUPPORTED
            },
        )
        return CapabilitySnapshot(
            engineId = EngineId.DEEPSEEK_HARNESS,
            runtimeId = RuntimeId.LOCAL_DSH_HOST,
            runtimeState = state,
            cliVersion = probe.protocolVersion,
            protocolDigest = probe.diagnosticCode,
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "dsh:${probe.protocolVersion ?: "none"}:${probe.hostEpoch}",
            textInput = cap(true),
            streaming = cap(true),
            functionTools = cap(false),
            webSearch = cap(false),
            structuredOutput = cap(false),
            attachments = cap(false),
            interrupt = cap(true),
            resume = cap(true),
            workspaceRead = cap(false),
            patchProposal = cap(false),
            commandExecution = cap(false),
            approvals = cap(true),
            usageReporting = cap(true),
            verifiedInstallation = probe.hostPaired && probe.sessionProtocolSupported,
        )
    }

    override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession {
        check(plan.funding is FundingRef.HostAccount) { "DSH_REQUIRES_HOST_ACCOUNT" }
        check(pendingCancelByChat[plan.chatId] != true) { "DSH_CANCEL_PENDING" }
        val probe = sessionClient.probeCapability()
        check(probe.hostPaired) { "HOST_NOT_INSTALLED" }
        check(probe.accountSignedIn) { "GRANT_REQUIRED" }
        check(probe.sessionProtocolSupported) { "HOST_SESSION_UNSUPPORTED" }
        return LiveDshSession(
            client = sessionClient,
            plan = plan,
            resumeRef = resume,
            hostEpoch = probe.hostEpoch,
            onCancelPendingChanged = { pending ->
                if (pending) pendingCancelByChat[plan.chatId] = true
                else pendingCancelByChat.remove(plan.chatId)
            },
        )
    }
}

internal class LiveDshSession(
    private val client: DshSessionClient,
    private val plan: TurnPlan,
    private val resumeRef: ResumeRef?,
    private val hostEpoch: Long,
    private val onCancelPendingChanged: (Boolean) -> Unit,
) : EngineSession {
    private val closed = AtomicBoolean(false)
    @Volatile
    private var sessionId: String? = resumeRef?.threadId
    @Volatile
    private var lastCursorSeq: Long = 0L
    @Volatile
    private var reducer: DshEventReducer? = null

    override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
        var cursorSeq: Long
        val activeSessionId = if (!sessionId.isNullOrBlank()) {
            val sid = sessionId!!
            cursorSeq = client.verifySessionExists(sid).getOrThrow()
            sid
        } else {
            val created = client.createSession(
                workspaceId = plan.workspaceBindings.firstOrNull()?.displayPath,
                cwd = plan.workspaceBindings.firstOrNull()?.hostPath,
            ).getOrThrow()
            cursorSeq = created.initialSeq
            created.sessionId
        }
        sessionId = activeSessionId
        lastCursorSeq = cursorSeq

        // Explicitly select and verify the requested model via `session/selectModel`.
        if (plan.modelId.isNotBlank()) {
            val sel = client.selectModel(activeSessionId, plan.modelId).getOrThrow()
            check(sel.selected) { "DSH_MODEL_SELECT_REJECTED" }
        }

        val activeReducer = DshEventReducer(
            runId = run.runId,
            hostEpoch = hostEpoch,
            expectedSessionId = activeSessionId,
            policyRevision = plan.policyRevision,
            confirmedModelId = plan.modelId,
            codec = client.gateway.codec,
        )
        reducer = activeReducer

        // Establish `session/follow` opening snapshot BEFORE submitting `session/prompt`.
        val initialFollow = client.followEvents(activeSessionId, cursorSeq, timeoutMs = 1_000L).getOrThrow()
        check(initialFollow.subscribed) { "DSH_FOLLOW_NOT_SUBSCRIBED" }
        activeReducer.applySurfaceOp(initialFollow.surfaceOp)
        cursorSeq = initialFollow.nextSeq
        lastCursorSeq = cursorSeq

        val requestId = "req_${run.runId.value}_${UUID.randomUUID().toString().take(8)}"
        val ack = client.submitPrompt(
            sessionId = activeSessionId,
            requestId = requestId,
            promptText = run.promptText,
            mode = "queue",
        ).getOrThrow()
        check(ack.accepted) { "DSH_PROMPT_REJECTED" }

        if (!ack.turnId.isNullOrBlank()) {
            sink.onEvent(
                EngineEvent.Started(
                    runId = run.runId,
                    threadId = activeSessionId,
                    remoteTurnId = ack.turnId,
                    hostEpoch = hostEpoch,
                    confirmedModelId = plan.modelId,
                    confirmedProviderId = "dsh_host",
                ),
            )
        }

        var consecutiveFailures = 0
        while (!closed.get() && !activeReducer.isTerminal() && currentCoroutineContext().isActive) {
            val pageResult = client.followEvents(activeSessionId, cursorSeq, timeoutMs = 10_000L)
            if (pageResult.isFailure) {
                val err = pageResult.exceptionOrNull()
                if (err is DshProtocolConflictException) {
                    onCancelPendingChanged(false)
                    sink.onEvent(
                        EngineEvent.Terminal(
                            runId = run.runId,
                            status = EngineTerminalStatus.UNCERTAIN,
                            errorCode = err.code,
                            safeMessage = "DSH 协议校验冲突，结果待核对",
                        ),
                    )
                    return
                }
                consecutiveFailures++
                if (consecutiveFailures >= 3) {
                    sink.onEvent(
                        EngineEvent.Terminal(
                            runId = run.runId,
                            status = EngineTerminalStatus.UNCERTAIN,
                            errorCode = "DSH_HOST_DISCONNECTED",
                            safeMessage = "与本机 DSH Host 连接断开，发送状态待核对",
                        ),
                    )
                    return
                }
                delay(500L)
                continue
            }
            consecutiveFailures = 0
            val page = pageResult.getOrThrow()
            if (page.surfaceOp != DshSurfaceOp.APPEND) {
                activeReducer.applySurfaceOp(page.surfaceOp)
            }
            // If `session/follow` detected a forward sequence gap, backfill missing events first.
            val gap = page.gapRange
            if (gap != null && !gap.isEmpty()) {
                val backfill = client.backfillEvents(activeSessionId, gap.first, gap.last)
                if (backfill.isFailure) {
                    onCancelPendingChanged(false)
                    sink.onEvent(
                        EngineEvent.Terminal(
                            runId = run.runId,
                            status = EngineTerminalStatus.UNCERTAIN,
                            errorCode = "DSH_SEQ_GAP_BACKFILL_FAILED",
                            safeMessage = "DSH 事件流存在缺口且回补失败，结果待核对",
                        ),
                    )
                    return
                }
                for (missing in backfill.getOrThrow().events) {
                    for (ev in activeReducer.reduce(missing)) {
                        sink.onEvent(ev)
                        if (ev is EngineEvent.Terminal) {
                            onCancelPendingChanged(false)
                            return
                        }
                    }
                }
            }
            cursorSeq = maxOf(cursorSeq, page.nextSeq)
            lastCursorSeq = cursorSeq
            for (raw in page.events) {
                val mapped = activeReducer.reduce(raw)
                for (event in mapped) {
                    sink.onEvent(event)
                    if (event is EngineEvent.Terminal) {
                        onCancelPendingChanged(false)
                        return
                    }
                }
            }
            if (page.terminalReached && !activeReducer.isTerminal()) {
                onCancelPendingChanged(false)
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = EngineTerminalStatus.UNCERTAIN,
                        errorCode = "DSH_TERMINAL_WITHOUT_TURN_END",
                        safeMessage = "会话流已结束但缺少回合终态，状态待核对",
                    ),
                )
                return
            }
        }
    }

    override suspend fun interrupt(run: RunId): InterruptReceipt {
        val sid = sessionId ?: return InterruptReceipt(run, InterruptAckState.NOT_FOUND)
        if (reducer?.isTerminal() == true) {
            return InterruptReceipt(run, InterruptAckState.ALREADY_TERMINAL)
        }
        onCancelPendingChanged(true)
        return client.cancelSession(sid).fold(
            onSuccess = { accepted ->
                if (accepted) InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
                else {
                    onCancelPendingChanged(false)
                    InterruptReceipt(run, InterruptAckState.FAILED, "DSH_CANCEL_REJECTED")
                }
            },
            onFailure = { err ->
                InterruptReceipt(run, InterruptAckState.FAILED, err.message)
            },
        )
    }

    override suspend fun decideConfirmed(request: PendingRequestRef, decision: UserDecision): DecideOutcome {
        val sid = sessionId ?: return DecideOutcome.NOT_FOUND
        if (request.hostEpoch != hostEpoch || request.threadId != sid) return DecideOutcome.STALE_EPOCH
        val activeReducer = reducer ?: return DecideOutcome.NOT_FOUND
        if (!activeReducer.hasPendingApproval(request.rpcId)) return DecideOutcome.NOT_FOUND
        return client.respondApproval(sid, request.rpcId, decision.wireValue).fold(
            onSuccess = { DecideOutcome.CONFIRMED },
            onFailure = { DecideOutcome.SEND_FAILED },
        )
    }

    override suspend fun decide(request: PendingRequestRef, decision: UserDecision) {
        decideConfirmed(request, decision)
    }

    /**
     * Real journal-backed reconciliation: reads session snapshot and events past [lastCursorSeq]
     * and reduces them to determine truthful terminal vs still-running state.
     */
    override suspend fun reconcile(run: RunId): ReconcileResult {
        val sid = sessionId ?: return ReconcileResult(run, ReconcileStatus.UNCERTAIN_MANUAL_CHECK, terminalCode = "NO_SESSION_ID")
        val headSeq = client.verifySessionExists(sid).getOrElse {
            return ReconcileResult(run, ReconcileStatus.UNCERTAIN_MANUAL_CHECK, terminalCode = "DSH_HOST_UNREACHABLE")
        }
        val activeReducer = reducer
        if (activeReducer != null && activeReducer.isTerminal()) {
            return mapTerminalToReconcile(run, activeReducer)
        }
        val fromSeq = (lastCursorSeq + 1L).coerceAtLeast(0L)
        if (headSeq >= fromSeq) {
            val replay = client.backfillEvents(sid, fromSeq, headSeq).getOrElse { err ->
                val code = (err as? DshProtocolConflictException)?.code ?: "DSH_RECONCILE_BACKFILL_FAILED"
                return ReconcileResult(run, ReconcileStatus.UNCERTAIN_MANUAL_CHECK, terminalCode = code)
            }
            val replayReducer = activeReducer ?: DshEventReducer(
                runId = run,
                hostEpoch = hostEpoch,
                expectedSessionId = sid,
                policyRevision = plan.policyRevision,
                confirmedModelId = plan.modelId,
                codec = client.gateway.codec,
            )
            for (ev in replay.events) {
                replayReducer.reduce(ev)
            }
            if (replayReducer.isTerminal()) {
                return mapTerminalToReconcile(run, replayReducer)
            }
        }
        return ReconcileResult(run, ReconcileStatus.STILL_RUNNING)
    }

    private fun mapTerminalToReconcile(run: RunId, r: DshEventReducer): ReconcileResult = when (r.terminalStatus()) {
        EngineTerminalStatus.COMPLETED -> ReconcileResult(
            runId = run,
            status = ReconcileStatus.COMPLETED_RECONCILED,
            finalText = r.accumulatedText().takeIf { it.isNotBlank() },
        )
        EngineTerminalStatus.INTERRUPTED -> ReconcileResult(
            runId = run,
            status = ReconcileStatus.INTERRUPTED_RECONCILED,
            finalText = r.accumulatedText().takeIf { it.isNotBlank() },
        )
        EngineTerminalStatus.FAILED -> ReconcileResult(
            runId = run,
            status = ReconcileStatus.FAILED_RECONCILED,
            terminalCode = r.terminalErrorCode() ?: "DSH_TURN_FAILED",
        )
        else -> ReconcileResult(
            runId = run,
            status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
            terminalCode = r.terminalErrorCode() ?: "DSH_UNCERTAIN",
        )
    }

    override suspend fun close(reason: CloseReason) {
        if (!closed.compareAndSet(false, true)) return
        if (reducer?.isTerminal() == true) {
            onCancelPendingChanged(false)
        }
    }
}
