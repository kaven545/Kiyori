package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineEventSink
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EnginePlanStep
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EngineUsageReport
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.engines.UserDecision
import com.kiyori.data.engines.EngineBindingRepository
import com.kiyori.data.engines.EngineRunRepository
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class EngineActivityItemSnapshot(
    val itemId: String,
    val kind: EngineItemKind,
    val state: String,
    val summary: String,
)

data class EngineActivitySnapshot(
    val chatId: String,
    val runId: RunId,
    val engineId: String,
    val phase: EngineRunPhase,
    val stopping: Boolean = false,
    val queued: Boolean = false,
    val items: List<EngineActivityItemSnapshot> = emptyList(),
    val planSteps: List<EnginePlanStep> = emptyList(),
    val pendingApproval: PendingRequestRef? = null,
    val terminalOutputTail: String = "",
    val diffFiles: List<String> = emptyList(),
    val usage: EngineUsageReport? = null,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val lastEventAtMillis: Long = System.currentTimeMillis(),
    val errorCode: String? = null,
)

/**
 * Coordinates external-engine turns (Codex or test adapters like `fake-dsh`) inside Kiyori's
 * sole [ChatTurnAdmissionCoordinator] slot. Persists run/item milestones, maintains a single
 * zero-jitter [EngineActivitySnapshot] per chat, and routes interrupt/approval decisions safely.
 */
class ExternalEngineTurnRunner(
    private val adapterResolver: (com.kiyori.capability.engines.EngineId) -> EngineAdapter?,
    private val bindingRepository: EngineBindingRepository?,
    private val runRepository: EngineRunRepository?,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val saveUsage: suspend (TurnPlan, EngineUsageReport, Long) -> Unit = { _, _, _ -> },
) {
    // A single companion owns a partition at a time. Wait before acquiring a lease or sending
    // any RPC, and keep the queue cancellable using the original per-chat admission job.
    private val gate = kotlinx.coroutines.sync.Mutex()
    private data class Waiting(val runId: RunId, val turnId: Long, val job: kotlinx.coroutines.Job)
    private val waiting = ConcurrentHashMap<String, Waiting>()
    private val activeSessions = ConcurrentHashMap<String, ActiveExternalRun>()
    private val _activityByChat = MutableStateFlow<Map<String, EngineActivitySnapshot>>(emptyMap())
    val activityByChat: StateFlow<Map<String, EngineActivitySnapshot>> = _activityByChat.asStateFlow()

    private data class ActiveExternalRun(
        val runId: RunId,
        val turnId: Long,
        val session: EngineSession,
        val plan: TurnPlan,
    )

    fun hasActiveRun(chatId: String): Boolean = activeSessions.containsKey(chatId) || waiting.containsKey(chatId)

    suspend fun interrupt(chatId: String, expectedTurnId: Long? = null, expectedRun: RunId? = null): Boolean {
        waiting[chatId]?.let { item ->
            if ((expectedRun == null || item.runId == expectedRun) &&
                (expectedTurnId == null || item.turnId == expectedTurnId) && waiting.remove(chatId, item)) {
                item.job.cancel()
                return true
            }
        }
        val active = activeSessions[chatId] ?: return false
        if (expectedRun != null && active.runId != expectedRun) return false
        if (expectedTurnId != null && active.turnId != expectedTurnId) return false
        updateActivity(chatId) { it.copy(stopping = true, lastEventAtMillis = clockMillis()) }
        return active.session.interrupt(active.runId).state ==
            com.kiyori.capability.engines.InterruptAckState.ACCEPTED_WAITING_TERMINAL
    }

    suspend fun submitApprovalDecision(
        chatId: String,
        request: PendingRequestRef,
        decision: UserDecision,
    ): Boolean {
        val active = activeSessions[chatId] ?: return false
        active.session.decide(request, decision)
        updateActivity(chatId) { current ->
            if (current.pendingApproval?.rpcId == request.rpcId && current.pendingApproval.hostEpoch == request.hostEpoch) {
                current.copy(
                    pendingApproval = null,
                    phase = EngineRunPhase.RUNNING,
                    lastEventAtMillis = clockMillis(),
                )
            } else {
                current
            }
        }
        return true
    }

    suspend fun execute(
        receipt: ChatTurnSubmissionReceipt,
        plan: TurnPlan,
        promptText: String,
        publicationPort: TurnPublicationPort,
    ) {
        val runId = RunId(receipt.submissionId)
        val adapter = adapterResolver(plan.engine)
            ?: run {
                publicationPort.publishFinalReceipt(
                    receipt,
                    InputProcessingState.Error("Engine unavailable: ${plan.engine.value}"),
                    null,
                )
                return
            }

        val now = clockMillis()
        publishActivity(
            EngineActivitySnapshot(
                chatId = plan.chatId,
                runId = runId,
                engineId = plan.engine.value,
                phase = EngineRunPhase.PREPARED,
                startedAtMillis = now,
                lastEventAtMillis = now,
            ),
        )

        var ownsGate = false
        val slot = Waiting(runId, receipt.turnId, requireNotNull(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]))
        var session: EngineSession? = null
        val textBuffers = LinkedHashMap<String, StringBuilder>()
        val terminalTail = StringBuilder()
        var currentPhase = EngineRunPhase.PREPARED
        var terminalStatus: EngineTerminalStatus? = null
        var published: ChatMessage? = null
        var closeReason = CloseReason.IDLE_RECLAIM
        var finalState: InputProcessingState = InputProcessingState.Idle
        try {
            val binding = bindingRepository?.let { repo ->
                repo.getResolvedBinding(plan.chatId) ?: repo.bindChat(
                    chatId = plan.chatId, engineId = plan.engine, runtimeId = plan.runtime,
                    funding = plan.funding, modelId = plan.modelId, modelLabel = plan.modelId,
                    effortId = plan.effortId, initialId = plan.bindingId, parentChatId = plan.parentChatId,
                )
            }
            if (binding != null) {
                check(!binding.corrupted && binding.entity.bindingId == plan.bindingId.value &&
                    binding.entity.revision == plan.revision) { "BINDING_CHANGED" }
            }
            // The same admission slot owns both messages. The assistant must follow the persisted user.
            publicationPort.persistUserMessage(plan.chatId, promptText)
            var assistantMessage = publicationPort.allocateAssistantMessage(
                chatId = plan.chatId, providerLabel = plan.engine.value, modelLabel = plan.modelId,
            )
            publicationPort.updateInputProcessingState(
                plan.chatId,
                InputProcessingState.Processing("Running ${plan.engine.value}…"),
            )

            val resumeRef = binding?.localLink?.remoteThreadId?.let { tid ->
                ResumeRef(threadId = tid, workspaceGrantId = plan.workspaceGrantId)
            }

            runRepository?.createPreparedRun(
                runId = runId,
                bindingId = plan.bindingId,
                bindingRevision = plan.revision,
                messageTimestamp = assistantMessage.timestamp,
            )

            if (plan.engine == com.kiyori.capability.engines.EngineId.CODEX) {
                check(waiting.putIfAbsent(plan.chatId, slot) == null)
                if (gate.isLocked) updateActivity(plan.chatId) { it.copy(queued = true) }
                gate.lock(slot)
                ownsGate = true
                updateActivity(plan.chatId) { it.copy(queued = false) }
                slot.job.ensureActive()
            }
            session = adapter.open(plan, resumeRef)
            activeSessions[plan.chatId] = ActiveExternalRun(
                runId = runId,
                turnId = receipt.turnId,
                session = session,
                plan = plan,
            )

            waiting.remove(plan.chatId, slot)
            slot.job.ensureActive()
            val inputDigest = sha256Hex("${plan.chatId}|${plan.modelId}|$promptText")
            runRepository?.markStartIntent(
                runId = runId,
                bindingId = plan.bindingId,
                hostEpoch = 0L,
                remoteThreadId = resumeRef?.threadId,
                inputDigest = inputDigest,
            )
            currentPhase = EngineRunPhase.START_INTENT
            updateActivity(plan.chatId) { it.copy(phase = EngineRunPhase.START_INTENT, lastEventAtMillis = clockMillis()) }

            var lastPersistMillis = 0L
            var pendingBytesSinceCheckpoint = 0

            val sink = EngineEventSink { event ->
                val eventNow = clockMillis()
                when (event) {
                    is EngineEvent.Started -> {
                        currentPhase = EngineRunPhase.RUNNING
                        bindingRepository?.attachRemoteThread(plan.bindingId, event.threadId)
                        runRepository?.markRunning(runId, event.threadId, event.remoteTurnId, event.hostEpoch)
                        updateActivity(plan.chatId) { it.copy(phase = EngineRunPhase.RUNNING, lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.TextDelta -> {
                        textBuffers.getOrPut(event.itemId) { StringBuilder() }.append(event.delta)
                        pendingBytesSinceCheckpoint += event.delta.length
                        if (eventNow - lastPersistMillis >= CHECKPOINT_INTERVAL_MS ||
                            pendingBytesSinceCheckpoint >= CHECKPOINT_CHAR_THRESHOLD
                        ) {
                            assistantMessage = assistantMessage.copy(content = combineText(textBuffers))
                            publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
                            lastPersistMillis = eventNow
                            pendingBytesSinceCheckpoint = 0
                        }
                        updateActivity(plan.chatId) { it.copy(lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.ItemUpsert -> {
                        if (event.kind == EngineItemKind.AGENT_MESSAGE && event.finalText != null) {
                            textBuffers[event.itemId] = StringBuilder(event.finalText)
                            assistantMessage = assistantMessage.copy(content = combineText(textBuffers))
                            publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
                        }
                        runRepository?.upsertItem(runId, event.itemId, event.kind, event.state, event.safeSummary)
                        updateActivity(plan.chatId) { current ->
                            val updated = current.items.filterNot { it.itemId == event.itemId } +
                                EngineActivityItemSnapshot(event.itemId, event.kind, event.state, event.safeSummary)
                            current.copy(items = updated, lastEventAtMillis = eventNow)
                        }
                    }

                    is EngineEvent.PlanChanged -> {
                        updateActivity(plan.chatId) { it.copy(planSteps = event.steps, lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.ApprovalRequested -> {
                        currentPhase = EngineRunPhase.WAITING_APPROVAL
                        // Checkpoint visible text immediately before entering approval wait.
                        if (textBuffers.isNotEmpty()) {
                            assistantMessage = assistantMessage.copy(content = combineText(textBuffers))
                            publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
                        }
                        runRepository?.transitionPhase(runId, EngineRunPhase.RUNNING, EngineRunPhase.WAITING_APPROVAL)
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = EngineRunPhase.WAITING_APPROVAL,
                                pendingApproval = event.request,
                                lastEventAtMillis = eventNow,
                            )
                        }
                    }

                    is EngineEvent.ApprovalCleared -> {
                        currentPhase = EngineRunPhase.RUNNING
                        runRepository?.transitionPhase(runId, EngineRunPhase.WAITING_APPROVAL, EngineRunPhase.RUNNING)
                        updateActivity(plan.chatId) { current ->
                            val cleared = if (current.pendingApproval?.rpcId == event.rpcId) null else current.pendingApproval
                            current.copy(phase = EngineRunPhase.RUNNING, pendingApproval = cleared, lastEventAtMillis = eventNow)
                        }
                    }

                    is EngineEvent.ToolProgress -> {
                        if (!event.outputDelta.isNullOrEmpty()) {
                            terminalTail.append(event.outputDelta)
                            if (terminalTail.length > MAX_TERMINAL_TAIL_CHARS) {
                                terminalTail.delete(0, terminalTail.length - MAX_TERMINAL_TAIL_CHARS)
                            }
                        }
                        updateActivity(plan.chatId) {
                            it.copy(terminalOutputTail = terminalTail.toString(), lastEventAtMillis = eventNow)
                        }
                    }

                    is EngineEvent.DiffReady -> {
                        updateActivity(plan.chatId) {
                            it.copy(diffFiles = event.affectedFiles, lastEventAtMillis = eventNow)
                        }
                    }

                    is EngineEvent.UsageObserved -> {
                        updateActivity(plan.chatId) { it.copy(usage = event.usage, lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.Terminal -> {
                        terminalStatus = event.status
                        val nextPhase = when (event.status) {
                            EngineTerminalStatus.COMPLETED -> EngineRunPhase.COMPLETED
                            EngineTerminalStatus.INTERRUPTED -> EngineRunPhase.INTERRUPTED
                            EngineTerminalStatus.FAILED -> EngineRunPhase.FAILED
                            EngineTerminalStatus.UNCERTAIN -> EngineRunPhase.UNCERTAIN
                        }
                        runRepository?.transitionPhase(
                            runId = runId,
                            expectedPhase = currentPhase,
                            nextPhase = nextPhase,
                            terminalCode = event.errorCode,
                            messageTimestamp = assistantMessage.timestamp,
                        )
                        currentPhase = nextPhase
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = nextPhase,
                                stopping = false,
                                pendingApproval = null,
                                errorCode = event.errorCode,
                                lastEventAtMillis = eventNow,
                            )
                        }
                    }
                }
            }

            session.start(
                run = AdmittedRun(
                    runId = runId,
                    chatId = plan.chatId,
                    turnId = receipt.turnId,
                    promptText = promptText,
                    plan = plan,
                ),
                sink = sink,
            )

            // A failed nonessential write must not turn a completed, billable run into a retry.
            _activityByChat.value[plan.chatId]?.takeIf { it.runId == runId }?.usage?.let { report ->
                try {
                    withContext(kotlinx.coroutines.Dispatchers.IO) { saveUsage(plan, report, clockMillis()) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    updateActivity(plan.chatId) { it.copy(errorCode = it.errorCode ?: "USAGE_STORAGE_FAILED") }
                }
            }
            val finalText = combineText(textBuffers)
            assistantMessage = assistantMessage.copy(content = finalText)
            if (finalText.isNotEmpty()) {
                publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
            }

            finalState = when (terminalStatus) {
                EngineTerminalStatus.COMPLETED -> InputProcessingState.Completed
                EngineTerminalStatus.INTERRUPTED -> InputProcessingState.Idle
                else -> InputProcessingState.Error(_activityByChat.value[plan.chatId]?.errorCode ?: "CODEX_TURN_INCOMPLETE")
            }
        } catch (cancelled: CancellationException) {
            closeReason = CloseReason.USER_STOP
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message?.takeIf {
                it in setOf("CODE_HOST_FAILED", "CODEX_AUTH_FAILED", "CODEX_RUNTIME_BUSY", "CODEX_BINARY_UNAVAILABLE", "BINDING_CHANGED",
                    "BIND_TIMEOUT", "HELLO_TIMEOUT", "BIND_PERMISSION_DENIED", "COMPANION_PACKAGE_NOT_FOUND")
            } ?: "CODEX_TURN_FAILED"
            updateActivity(plan.chatId) { it.copy(errorCode = reason) }
            finalState = InputProcessingState.Error(reason)
        } finally {
            withContext(NonCancellable) {
                try {
                    activeSessions.computeIfPresent(plan.chatId) { _, existing ->
                        if (existing.runId == runId) null else existing
                    }
                    waiting.remove(plan.chatId, slot)
                    runCatching { session?.close(closeReason) }
                    if (ownsGate) gate.unlock(slot)
                    if (terminalStatus == null) {
                        // After START_INTENT a broken pipe is not proof that the server ignored the turn.
                        val phase = if (currentPhase == EngineRunPhase.PREPARED && closeReason == CloseReason.USER_STOP)
                            EngineRunPhase.INTERRUPTED else if (currentPhase == EngineRunPhase.PREPARED) EngineRunPhase.FAILED
                            else EngineRunPhase.UNCERTAIN
                        updateActivity(plan.chatId) { it.copy(phase = phase, stopping = false, queued = false, pendingApproval = null) }
                        runCatching {
                            runRepository?.transitionPhase(runId, currentPhase, phase, terminalCode = "SESSION_ENDED")
                            runRepository?.expireUnclaimedActions(runId, "SESSION_ENDED")
                        }
                    }
                    publicationPort.updateInputProcessingState(plan.chatId, finalState)
                } finally {
                    publicationPort.publishFinalReceipt(receipt, finalState, published?.takeIf { it.content.isNotEmpty() })
                }
            }
        }
    }

    private fun combineText(buffers: Map<String, StringBuilder>): String =
        buffers.values.joinToString("\n") { it.toString() }.trim()

    private fun publishActivity(snapshot: EngineActivitySnapshot) {
        _activityByChat.update { map -> map + (snapshot.chatId to snapshot) }
    }

    private fun updateActivity(chatId: String, transform: (EngineActivitySnapshot) -> EngineActivitySnapshot) {
        _activityByChat.update { map ->
            val current = map[chatId] ?: return@update map
            map + (chatId to transform(current))
        }
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val CHECKPOINT_INTERVAL_MS = 500L
        private const val CHECKPOINT_CHAR_THRESHOLD = 8 * 1024
        private const val MAX_TERMINAL_TAIL_CHARS = 64 * 1024
    }
}
