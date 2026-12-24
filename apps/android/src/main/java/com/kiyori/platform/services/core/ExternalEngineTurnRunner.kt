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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class EngineActivityItemSnapshot(
    val itemId: String,
    val kind: EngineItemKind,
    val state: String,
    val summary: String,
    val toolName: String? = null,
    val detailInput: String? = null,
    val detailOutput: String? = null,
    val imagePath: String? = null,
    val hostOutcome: String? = null,
    val replyState: String? = null,
    val remoteOutcome: String? = null,
) {
    val isTerminalState: Boolean
        get() = state in TERMINAL_ITEM_STATES

    companion object {
        val TERMINAL_ITEM_STATES = setOf("COMPLETED", "FAILED", "CANCELLED", "CANCELED", "UNKNOWN")
    }
}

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
    val pendingApprovals: List<PendingRequestRef> = emptyList(),
    val terminalOutputTail: String = "",
    val reasoningPreview: String = "",
    val diffFiles: List<String> = emptyList(),
    val usage: EngineUsageReport? = null,
    val steerCount: Int = 0,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val lastEventAtMillis: Long = System.currentTimeMillis(),
    val errorCode: String? = null,
    val lastMeaningfulProgressAtMillis: Long = lastEventAtMillis,
    val lastMeaningfulProgressElapsedMs: Long = 0L,
    val hasAgentTextDelta: Boolean = false,
    val usageBindingId: String? = null,
    val streamedCharacters: Long = 0,
    val usageObservedThisTurn: Boolean = false,
    val contextObservedThisTurn: Boolean = false,
    val activeStreamingMessageId: String? = null,
    val lastSavedFileName: String? = null,
    val lastSavedFileBytes: Long? = null,
    val stoppingOutcome: String? = null,
    val approvalErrorCode: String? = null,
    val budgetLimit: Int = 48,
    val budgetUsed: Int = 0,
    val budgetReserved: Int = 0,
    val budgetOrdinaryRemaining: Int = 48,
    val budgetHardRemaining: Int = 48,
    val budgetPhase: String = "NORMAL",
    val artifactReceipts: List<com.kiyori.capability.engines.WorkspaceArtifactReceipt> = emptyList(),
)

/**
 * Projects ordered Codex stream events (reasoning, web search, V8 code exec, dynamic Kiyori tools,
 * auto-approval review, images, and assistant prose) into Kiyori's standard `<think>` + `<tool>` +
 * `<tool_result>` + Markdown stream so `ExecutionTracePanel` and `TraceTimelineDrawer` render the
 * complete process live AND preserve it permanently in chat history.
 */
internal class CodexMessageProjector {
    private sealed class Segment(val id: String) {
        class Think(id: String, val text: StringBuilder = StringBuilder(), var closed: Boolean = false) : Segment(id)
        class Tool(
            id: String,
            var toolName: String,
            var paramKey: String,
            var input: String,
            val output: StringBuilder = StringBuilder(),
            var state: String = "IN_PROGRESS",
            var imagePath: String? = null,
        ) : Segment(id)
        class Text(id: String, val text: StringBuilder = StringBuilder()) : Segment(id)
        class Note(id: String, var text: String) : Segment(id)
    }

    private val segments = LinkedHashMap<String, Segment>()

    @Synchronized
    fun appendReasoning(itemId: String, delta: String) {
        val seg = segments.getOrPut("think:$itemId") { Segment.Think("think:$itemId") } as Segment.Think
        seg.text.append(delta)
    }

    @Synchronized
    fun finishReasoning(itemId: String, finalText: String?) {
        val seg = segments.getOrPut("think:$itemId") { Segment.Think("think:$itemId") } as Segment.Think
        if (!finalText.isNullOrBlank()) {
            seg.text.clear()
            seg.text.append(finalText)
        }
        seg.closed = true
    }

    @Synchronized
    fun upsertTool(
        itemId: String,
        toolName: String,
        paramKey: String,
        input: String?,
        output: String?,
        state: String,
        imagePath: String? = null,
    ) {
        val key = "tool:$itemId"
        val seg = segments.getOrPut(key) {
            Segment.Tool(key, toolName, paramKey, input.orEmpty(), state = state, imagePath = imagePath)
        } as Segment.Tool
        if (toolName.isNotBlank()) seg.toolName = toolName
        if (!input.isNullOrBlank()) seg.input = input
        if (!output.isNullOrBlank()) {
            seg.output.clear()
            seg.output.append(output)
        }
        // Never allow a late IN_PROGRESS event to regress an already-terminal tool state.
        if (seg.state !in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES ||
            state in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES
        ) {
            seg.state = state
        }
        if (!imagePath.isNullOrBlank()) seg.imagePath = imagePath
    }

    @Synchronized
    fun appendToolOutput(itemId: String, delta: String) {
        val key = "tool:$itemId"
        val seg = segments[key] as? Segment.Tool ?: return
        if (seg.output.length < MAX_TOOL_OUTPUT_CHARS) {
            seg.output.append(delta.take(MAX_TOOL_OUTPUT_CHARS - seg.output.length))
        }
    }

    @Synchronized
    fun appendText(itemId: String, delta: String) {
        val seg = segments.getOrPut("text:$itemId") { Segment.Text("text:$itemId") } as Segment.Text
        seg.text.append(delta)
    }

    @Synchronized
    fun calibrateText(itemId: String, finalText: String) {
        val seg = segments.getOrPut("text:$itemId") { Segment.Text("text:$itemId") } as Segment.Text
        seg.text.clear()
        seg.text.append(finalText)
    }

    @Synchronized
    fun appendNote(id: String, text: String) {
        segments["note:$id"] = Segment.Note("note:$id", text)
    }

    @Synchronized
    fun render(finalize: Boolean, terminalStatus: EngineTerminalStatus? = null): String = buildString {
        segments.values.forEach { seg ->
            when (seg) {
                is Segment.Think -> {
                    val body = seg.text.toString().trim()
                    if (body.isNotEmpty()) {
                        if (isNotEmpty()) append("\n\n")
                        append("<think>\n")
                        append(body)
                        append("\n</think>")
                    }
                }
                is Segment.Tool -> {
                    if (isNotEmpty()) append("\n\n")
                    val safeName = escapeAttr(seg.toolName)
                    val safeCallId = escapeAttr(seg.id.removePrefix("tool:"))
                    append("""<tool name="$safeName" provider_call_id="$safeCallId">""")
                    if (seg.input.isNotBlank()) {
                        append("""<param name="${escapeAttr(seg.paramKey)}">""")
                        append(escapeXmlBody(seg.input.take(2000)))
                        append("</param>")
                    }
                    append("</tool>\n")
                    val explicitlyDone = seg.state == "COMPLETED" || seg.state == "FAILED"
                    val isDone = finalize || explicitlyDone
                    // Never fabricate status="success" for an unfinished tool when the turn finalizes!
                    val statusAttr = when {
                        seg.state == "FAILED" -> """status="error""""
                        seg.state == "COMPLETED" -> """status="success""""
                        finalize && terminalStatus == EngineTerminalStatus.INTERRUPTED -> """status="cancelled""""
                        finalize && terminalStatus == EngineTerminalStatus.FAILED -> """status="error""""
                        finalize -> """status="unknown""""
                        else -> """provider_result_terminal="false""""
                    }
                    val resultBody = seg.output.toString().ifBlank {
                        when {
                            !isDone -> "Running..."
                            seg.state == "FAILED" -> "Failed"
                            seg.state == "COMPLETED" -> "Completed"
                            terminalStatus == EngineTerminalStatus.INTERRUPTED -> "Interrupted before completion"
                            else -> "Result unknown"
                        }
                    }
                    append("""<tool_result name="$safeName" provider_call_id="$safeCallId" $statusAttr><content>""")
                    append(escapeXmlBody(resultBody.take(MAX_TOOL_OUTPUT_CHARS)))
                    append("</content></tool_result>")
                    seg.imagePath?.takeIf { it.isNotBlank() }?.let { imgPath ->
                        val uri = if (imgPath.startsWith("file://") || imgPath.startsWith("content://")) imgPath else "file://$imgPath"
                        append("\n\n![Generated Image]($uri)")
                    }
                }
                is Segment.Text -> {
                    val body = seg.text.toString()
                    if (body.isNotEmpty()) {
                        if (isNotEmpty()) append("\n\n")
                        append(body)
                    }
                }
                is Segment.Note -> {
                    if (seg.text.isNotBlank()) {
                        if (isNotEmpty()) append("\n\n")
                        append(seg.text)
                    }
                }
            }
        }
    }.trim()

    /**
     * Clean user-facing answer projection (agentMessage body + confirmed images only,
     * excluding tool call parameters/results and thinking XML).
     */
    @Synchronized
    fun renderUserReadableAnswer(): String = buildString {
        segments.values.forEach { seg ->
            when (seg) {
                is Segment.Text -> {
                    val body = seg.text.toString().trim()
                    if (body.isNotEmpty()) {
                        if (isNotEmpty()) append("\n\n")
                        append(body)
                    }
                }
                is Segment.Tool -> {
                    seg.imagePath?.takeIf { it.isNotBlank() }?.let { imgPath ->
                        val uri = if (imgPath.startsWith("file://") || imgPath.startsWith("content://")) imgPath else "file://$imgPath"
                        if (isNotEmpty()) append("\n\n")
                        append("![Generated Image]($uri)")
                    }
                }
                else -> Unit
            }
        }
    }.trim()

    companion object {
        private const val MAX_TOOL_OUTPUT_CHARS = 6000

        private fun escapeAttr(raw: String): String =
            raw.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

        private fun escapeXmlBody(raw: String): String =
            raw.replace("</content>", "&lt;/content&gt;")
                .replace("</param>", "&lt;/param&gt;")
                .replace("</tool_result>", "&lt;/tool_result&gt;")
                .replace("</tool>", "&lt;/tool&gt;")
    }
}

/**
 * Coordinates external-engine turns (Codex or test adapters like `fake-dsh`) inside Kiyori's
 * sole [ChatTurnAdmissionCoordinator] slot. Persists run/item milestones, maintains a single
 * zero-jitter [EngineActivitySnapshot] per chat, projects execution trace into chat messages
 * and audit events, and routes interrupt/steer/compact/approval decisions safely.
 */
class ExternalEngineTurnRunner(
    private val adapterResolver: (com.kiyori.capability.engines.EngineId) -> EngineAdapter?,
    private val bindingRepository: EngineBindingRepository?,
    private val runRepository: EngineRunRepository?,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val elapsedClockMillis: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
    private val saveUsage: suspend (TurnPlan, EngineUsageReport, Long) -> Unit = { _, _, _ -> },
    private val onPlanUpdated: suspend (String, List<EnginePlanStep>) -> Unit = { _, _ -> },
    private val onAuditEvent: suspend (String, String, String, String?, String?) -> Unit = { _, _, _, _, _ -> },
    private val onEngineAuditEvent: (suspend (com.kiyori.capability.engines.EngineId, String, String, String, String?, String?) -> Unit)? = null,
    private val onTurnSettled: suspend (String, com.kiyori.capability.engines.EngineId, EngineTerminalStatus?) -> Unit = { _, _, _ -> },
    private val saveGeneratedImage: suspend (String, String) -> String? = { _, _ -> null },
    private val onCompactionObserved: suspend (String, String?, com.kiyori.capability.engines.EngineCompactionOrigin, String?, EngineUsageReport?) -> Unit = { _, _, _, _, _ -> },
    private val onArtifactPersisted: (suspend (com.kiyori.capability.engines.WorkspaceArtifactReceipt, Long?, Int) -> Unit)? = null,
    private val runJournal: com.kiyori.data.engines.RunJournal? = null,
    private val settlementCoordinator: RunSettlementCoordinator = RunSettlementCoordinator(runJournal),
    private val artifactIndex: com.kiyori.data.engines.ArtifactIndex? = null,
    private val deliveryCoordinator: com.kiyori.data.engines.RunDeliveryCoordinator? = null,
    private val sessionArbiter: com.kiyori.platform.engines.RuntimeSessionArbiter? = null,
) {
    // A single companion owns a partition at a time. Wait before acquiring a lease or sending
    // any RPC, and keep the queue cancellable using the original per-chat admission job.
    private val gate = kotlinx.coroutines.sync.Mutex()
    private data class Waiting(val runId: RunId, val turnId: Long, val job: kotlinx.coroutines.Job)
    private val waiting = ConcurrentHashMap<String, Waiting>()
    private val activeSessions = ConcurrentHashMap<String, ActiveExternalRun>()
    val pendingInteractions = PendingInteractionStore()
    private val _activityByChat = MutableStateFlow<Map<String, EngineActivitySnapshot>>(emptyMap())
    val activityByChat: StateFlow<Map<String, EngineActivitySnapshot>> = _activityByChat.asStateFlow()

    private data class ActiveExternalRun(
        val runId: RunId,
        val turnId: Long,
        val session: EngineSession,
        val plan: TurnPlan,
        val assistantMessageTimestamp: Long? = null,
        val assistantVariantIndex: Int = 0,
    )

    fun activeAssistantVariantIndex(chatId: String): Int =
        activeSessions[chatId]?.assistantVariantIndex ?: 0

    fun dismissTerminalActivity(chatId: String) {
        _activityByChat.update { map ->
            val current = map[chatId] ?: return@update map
            if (current.phase.isTerminal) map - chatId else map
        }
    }

    fun hasActiveRun(chatId: String): Boolean = activeSessions.containsKey(chatId) || waiting.containsKey(chatId)

    fun isRunningLive(chatId: String): Boolean = activeSessions.containsKey(chatId)

    fun supportsLiveSteer(chatId: String): Boolean = activeSessions[chatId]?.session?.supportsSteer == true

    fun activeRunId(chatId: String): RunId? = activeSessions[chatId]?.runId

    fun activeAssistantMessageTimestamp(chatId: String): Long? = activeSessions[chatId]?.assistantMessageTimestamp

    /** S16: Live signal from ConversationTools when a workspace file/delete receipt commits. */
    fun recordCommittedArtifact(receipt: com.kiyori.capability.engines.WorkspaceArtifactReceipt) {
        val now = clockMillis()
        val elapsed = elapsedClockMillis()
        updateActivity(receipt.chatId) { current ->
            if (current.runId != receipt.runId) return@updateActivity current
            val deduped = current.artifactReceipts.filterNot {
                it.callId == receipt.callId && it.relativePath == receipt.relativePath
            } + receipt
            current.copy(
                artifactReceipts = deduped.takeLast(32),
                lastSavedFileName = receipt.fileName,
                lastSavedFileBytes = receipt.sizeBytes,
                lastEventAtMillis = now,
                lastMeaningfulProgressAtMillis = now,
                lastMeaningfulProgressElapsedMs = elapsed,
            )
        }
    }

    fun activeSessionInstanceId(chatId: String): String? =
        activeSessions[chatId]?.session?.sessionIdentity?.sessionInstanceId

    private fun runtimeDisplayLabel(engine: com.kiyori.capability.engines.EngineId): String =
        com.kiyori.capability.engines.RuntimeProfiles.forEngine(engine).displayName

    private suspend fun emitAuditEvent(
        engine: com.kiyori.capability.engines.EngineId,
        chatId: String,
        category: String,
        summary: String,
        detail: String?,
        terminalState: String?,
    ) {
        if (onEngineAuditEvent != null) {
            onEngineAuditEvent.invoke(engine, chatId, category, summary, detail, terminalState)
        } else {
            onAuditEvent(chatId, category, summary, detail, terminalState)
        }
    }

    suspend fun steer(chatId: String, text: String): Boolean =
        steerDetailed(chatId, text) is com.kiyori.capability.engines.SteerOutcome.Accepted

    /**
     * Typed in-turn steering with explicit delivery semantics (S10 / §7.1 / C02–C03).
     * Never silently falls back to queuing when delivery status is Unknown!
     */
    suspend fun steerDetailed(
        chatId: String,
        text: String,
        expectedRunId: RunId? = null,
    ): com.kiyori.capability.engines.SteerOutcome {
        val active = activeSessions[chatId]
            ?: return com.kiyori.capability.engines.SteerOutcome.RejectedBeforeSend("NO_ACTIVE_RUN")
        if (expectedRunId != null && active.runId != expectedRunId) {
            return com.kiyori.capability.engines.SteerOutcome.StaleDraft
        }
        val outcome = active.session.steerDetailed(active.runId, text)
        if (outcome is com.kiyori.capability.engines.SteerOutcome.Accepted) {
            val now = clockMillis()
            val elapsed = elapsedClockMillis()
            updateActivity(chatId) {
                it.copy(
                    steerCount = it.steerCount + 1,
                    lastEventAtMillis = now,
                    lastMeaningfulProgressAtMillis = now,
                    lastMeaningfulProgressElapsedMs = elapsed,
                )
            }
            runCatching { emitAuditEvent(active.plan.engine, chatId, "MESSAGE", "${runtimeDisplayLabel(active.plan.engine)} 实时引导指令", text.take(500), null) }
        }
        return outcome
    }

    suspend fun compactActiveThread(chatId: String): Boolean {
        val active = activeSessions[chatId] ?: return false
        val ok = active.session.compactThread()
        if (ok) {
            runCatching { emitAuditEvent(active.plan.engine, chatId, "COMPACTION", "已请求压缩 ${runtimeDisplayLabel(active.plan.engine)} 会话上下文", null, null) }
        }
        return ok
    }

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
        val now = clockMillis()
        updateActivity(chatId) {
            it.copy(
                stopping = true,
                stoppingOutcome = "WAITING_TERMINAL",
                lastEventAtMillis = now,
                lastMeaningfulProgressAtMillis = now,
            )
        }
        val receipt = active.session.interrupt(active.runId)
        return if (receipt.state == com.kiyori.capability.engines.InterruptAckState.ACCEPTED_WAITING_TERMINAL) {
            true
        } else {
            updateActivity(chatId) {
                it.copy(
                    stopping = false,
                    stoppingOutcome = "VERIFY_REQUIRED",
                    errorCode = it.errorCode ?: "STOP_VERIFICATION_REQUIRED",
                    lastEventAtMillis = clockMillis(),
                )
            }
            false
        }
    }

    suspend fun reconcileActiveRun(chatId: String): com.kiyori.capability.engines.ReconcileResult? {
        val active = activeSessions[chatId] ?: return null
        return runCatching { active.session.reconcile(active.runId) }.getOrNull()
    }

    suspend fun submitApprovalDecision(
        chatId: String,
        request: PendingRequestRef,
        decision: UserDecision,
    ): Boolean = submitInteractionAnswer(
        chatId = chatId,
        request = request,
        answer = com.kiyori.capability.engines.InteractionAnswer.Decision(decision),
    )

    suspend fun submitInteractionAnswer(
        chatId: String,
        request: PendingRequestRef,
        answer: com.kiyori.capability.engines.InteractionAnswer,
    ): Boolean {
        val active = activeSessions[chatId] ?: return false
        // Atomic claim prevents double-clicking the same prompt into duplicate wire replies (P04).
        val claimed = pendingInteractions.claimForWrite(chatId, request)
        val hasEntry = pendingInteractions.entriesForChat(chatId).any { it.request.rpcId == request.rpcId }
        if (!claimed && hasEntry) {
            return false
        }
        val outcome = active.session.decideInteractionConfirmed(request, answer)
        if (outcome == com.kiyori.capability.engines.DecideOutcome.SEND_FAILED) {
            pendingInteractions.markWriteUncertain(chatId, request, "APPROVAL_REPLY_UNCONFIRMED")
            // R04 / P04: Never clear the interaction card or claim "submitted" when wire reply failed.
            updateActivity(chatId) { current ->
                current.copy(
                    approvalErrorCode = "APPROVAL_REPLY_UNCONFIRMED",
                    lastEventAtMillis = clockMillis(),
                )
            }
            return false
        }
        pendingInteractions.markWritten(chatId, request)
        val remaining = pendingInteractions.entriesForChat(chatId).map { it.request }
        if (outcome == com.kiyori.capability.engines.DecideOutcome.STALE_EPOCH ||
            outcome == com.kiyori.capability.engines.DecideOutcome.NOT_FOUND
        ) {
            updateActivity(chatId) { current ->
                current.copy(
                    pendingApproval = remaining.firstOrNull(),
                    pendingApprovals = remaining,
                    approvalErrorCode = null,
                    lastEventAtMillis = clockMillis(),
                )
            }
            return false
        }
        val now = clockMillis()
        val elapsed = elapsedClockMillis()
        updateActivity(chatId) { current ->
            current.copy(
                pendingApproval = remaining.firstOrNull(),
                pendingApprovals = remaining,
                approvalErrorCode = null,
                phase = if (remaining.isEmpty()) EngineRunPhase.RUNNING else EngineRunPhase.WAITING_APPROVAL,
                lastEventAtMillis = now,
                lastMeaningfulProgressAtMillis = now,
                lastMeaningfulProgressElapsedMs = elapsed,
            )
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
        val startElapsed = elapsedClockMillis()
        // Carry forward the last known usage for this chat so Turn #2+ never flashes 0%/empty
        // in the header context ring while waiting for the next thread/tokenUsage/updated event.
        val priorUsage = _activityByChat.value[plan.chatId]?.takeIf {
            it.engineId == plan.engine.value && it.usageBindingId == plan.bindingId.value
        }?.usage
        publishActivity(
            EngineActivitySnapshot(
                chatId = plan.chatId,
                runId = runId,
                engineId = plan.engine.value,
                phase = EngineRunPhase.PREPARED,
                startedAtMillis = now,
                lastEventAtMillis = now,
                lastMeaningfulProgressAtMillis = now,
                lastMeaningfulProgressElapsedMs = startElapsed,
                usageBindingId = plan.bindingId.value,
                usage = priorUsage,
            ),
        )

        var ownsGate = false
        val slot = Waiting(runId, receipt.turnId, requireNotNull(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]))
        var session: EngineSession? = null
        val projector = CodexMessageProjector()
        // Serialize all sink mutations and checkpoints across Codex reader & async dynamic-tool
        // coroutines so projector/StringBuilder/message updates never race or throw CME.
        val sinkMutex = kotlinx.coroutines.sync.Mutex()
        val terminalTail = StringBuilder()
        val reasoningTail = StringBuilder()
        var currentPhase = EngineRunPhase.PREPARED
        var openingSession = false
        var failureCode: String? = null
        var terminalStatus: EngineTerminalStatus? = null
        var allocatedAssistantMessage: ChatMessage? = null
        var published: ChatMessage? = null
        var closeReason = CloseReason.IDLE_RECLAIM
        var finalState: InputProcessingState = InputProcessingState.Idle
        var arbiterLease: com.kiyori.platform.engines.SessionLease? = null
        val turnStartedAtMillis = now
        var firstOutputAtMillis: Long? = null
        val auditedTerminalItemIds = mutableSetOf<String>()
        try {
            val binding = bindingRepository?.let { repo ->
                repo.getResolvedBinding(plan.chatId) ?: repo.bindChat(
                    chatId = plan.chatId, engineId = plan.engine, runtimeId = plan.runtime,
                    funding = plan.funding, modelId = plan.modelId, modelLabel = plan.modelId,
                    managedLoginId = plan.managedLoginId,
                    effortId = plan.effortId, initialId = plan.bindingId, parentChatId = plan.parentChatId,
                )
            }
            if (binding != null) {
                check(!binding.corrupted && binding.entity.bindingId == plan.bindingId.value &&
                    binding.entity.revision == plan.revision) { "BINDING_CHANGED" }
                // Seed persisted usage if in-memory activity had none (e.g. cold restart before first turn event).
                binding.localLink?.usage?.let { persistedUsage ->
                    updateActivity(plan.chatId) { current ->
                        if (current.usage == null) current.copy(usage = persistedUsage) else current
                    }
                }
            }
            // The same admission slot owns both messages. The assistant must follow the persisted user.
            publicationPort.persistUserMessage(plan.chatId, promptText)
            val assistantMessage = publicationPort.allocateAssistantMessage(
                chatId = plan.chatId, providerLabel = plan.engine.value, modelLabel = plan.modelId,
            )
            allocatedAssistantMessage = assistantMessage
            publicationPort.updateInputProcessingState(
                plan.chatId,
                InputProcessingState.Processing("Running ${plan.engine.value}…"),
            )

            val usageBeforeTurn = if (plan.engine == com.kiyori.capability.engines.EngineId.ANTIGRAVITY) {
                priorUsage ?: binding?.localLink?.usage
            } else binding?.localLink?.usage ?: priorUsage
            val resumeRef = binding?.localLink?.remoteThreadId?.let { tid ->
                ResumeRef(threadId = tid, workspaceGrantId = plan.workspaceGrantId)
            }

            runRepository?.createPreparedRun(
                runId = runId,
                bindingId = plan.bindingId,
                bindingRevision = plan.revision,
                messageTimestamp = assistantMessage.timestamp,
                variantIndex = assistantMessage.selectedVariantIndex,
            )
            // Anchor Room 37 TurnTargetEntity with real messageId + variantId + contentRevision CAS
            deliveryCoordinator?.registerTurnTargetByTimestamp(
                chatId = plan.chatId,
                messageTimestamp = assistantMessage.timestamp,
                variantIndexAtStart = assistantMessage.selectedVariantIndex,
                hostedRunId = runId.value,
            )

            if (plan.engine == com.kiyori.capability.engines.EngineId.CODEX) {
                check(waiting.putIfAbsent(plan.chatId, slot) == null)
                if (gate.isLocked) updateActivity(plan.chatId) { it.copy(queued = true) }
                gate.lock(slot)
                ownsGate = true
                updateActivity(plan.chatId) { it.copy(queued = false) }
                slot.job.ensureActive()
            } else if (plan.engine == com.kiyori.capability.engines.EngineId.ANTIGRAVITY && sessionArbiter != null) {
                check(waiting.putIfAbsent(plan.chatId, slot) == null)
                val key = com.kiyori.capability.engines.RuntimeRegistration.COMPANION_ANTIGRAVITY.instanceKey()
                if (sessionArbiter.activeLeaseCount(key) > 0) {
                    updateActivity(plan.chatId) { it.copy(queued = true) }
                }
                when (val outcome = sessionArbiter.acquire(
                    instanceKey = key,
                    ownerRef = "turn:${plan.chatId}:${runId.value}",
                    priority = com.kiyori.platform.engines.SessionRequestPriority.FOREGROUND_TURN,
                )) {
                    is com.kiyori.platform.engines.LeaseAcquireOutcome.Acquired -> {
                        arbiterLease = outcome.lease
                        updateActivity(plan.chatId) { it.copy(queued = false) }
                    }
                    is com.kiyori.platform.engines.LeaseAcquireOutcome.Rejected -> {
                        error(outcome.code)
                    }
                }
                slot.job.ensureActive()
            }
            openingSession = true
            session = adapter.open(plan, resumeRef)
            openingSession = false
            activeSessions[plan.chatId] = ActiveExternalRun(
                runId = runId,
                turnId = receipt.turnId,
                session = session,
                plan = plan,
                assistantMessageTimestamp = assistantMessage.timestamp,
                assistantVariantIndex = assistantMessage.selectedVariantIndex,
            )

            waiting.remove(plan.chatId, slot)
            slot.job.ensureActive()
            val sessionIdInfo = session.sessionIdentity
            val realHostEpoch = sessionIdInfo?.hostEpoch ?: 0L
            val inputDigest = sha256Hex(
                "${plan.chatId}|${plan.engine.value}|${plan.funding.kindId}|${plan.bindingId.value}|${plan.revision}|${plan.modelId}|${plan.effortId.orEmpty()}|${plan.resolvedServiceTierForTurn}|${plan.images.size}|$promptText",
            )
            // S06 / J01 / J03: Persist local run link with REAL handshake hostEpoch and separate policyRevision
            // BEFORE dispatching the turn; refuse dispatch on failure so no un-tracked billable request is sent.
            if (runJournal != null) {
                val intentRes = runJournal.recordStartIntent(
                    runId = runId,
                    bindingId = plan.bindingId,
                    hostEpoch = realHostEpoch,
                    remoteThreadId = resumeRef?.threadId,
                    inputDigest = inputDigest,
                    policyRevision = plan.policyRevision,
                    sessionInstanceId = sessionIdInfo?.sessionInstanceId,
                )
                check(intentRes !is com.kiyori.data.engines.RunJournalTransition.Conflict) {
                    "START_INTENT_PERSIST_FAILED"
                }
            } else if (runRepository != null) {
                val ok = runRepository.markStartIntent(
                    runId = runId,
                    bindingId = plan.bindingId,
                    hostEpoch = realHostEpoch,
                    remoteThreadId = resumeRef?.threadId,
                    inputDigest = inputDigest,
                )
                check(ok) { "START_INTENT_PERSIST_FAILED" }
            }
            currentPhase = EngineRunPhase.START_INTENT
            updateActivity(plan.chatId) {
                it.copy(
                    phase = EngineRunPhase.START_INTENT,
                    lastEventAtMillis = clockMillis(),
                    lastMeaningfulProgressElapsedMs = elapsedClockMillis(),
                )
            }

            var lastPersistMillis = 0L
            var pendingBytesSinceCheckpoint = 0

            suspend fun checkpointMessage(force: Boolean = false, finalize: Boolean = false) {
                val nowMs = clockMillis()
                if (!force && nowMs - lastPersistMillis < CHECKPOINT_INTERVAL_MS &&
                    pendingBytesSinceCheckpoint < CHECKPOINT_CHAR_THRESHOLD
                ) {
                    return
                }
                val rendered = projector.render(finalize = finalize)
                if (rendered.isNotEmpty()) {
                    val checkpoint = assistantMessage.copy(content = rendered)
                    publicationPort.updateAssistantMessage(plan.chatId, checkpoint)
                    published = checkpoint
                    lastPersistMillis = nowMs
                    pendingBytesSinceCheckpoint = 0
                }
            }

            val sink = EngineEventSink { event ->
                sinkMutex.withLock {
                val eventNow = clockMillis()
                val eventElapsed = elapsedClockMillis()
                val runtimeLabel = runtimeDisplayLabel(plan.engine)
                when (event) {
                    is EngineEvent.Started -> {
                        // R02: Capture expected phase BEFORE mutating currentPhase; never do bogus RUNNING -> RUNNING.
                        bindingRepository?.attachRemoteThread(
                            bindingId = plan.bindingId,
                            remoteThreadId = event.threadId,
                            confirmedModelId = event.confirmedModelId ?: plan.modelId,
                            confirmedEffortId = event.confirmedEffortId ?: plan.effortId,
                            toolDeclarationFingerprint = plan.toolDeclarationFingerprint.takeIf { it.isNotBlank() },
                        )
                        val markedRunning = if (runJournal != null) {
                            if (event.remoteTurnId.isNotBlank()) {
                                runJournal.markRunningVerified(
                                    runId = runId,
                                    bindingId = plan.bindingId,
                                    remoteThreadId = event.threadId,
                                    remoteTurnId = event.remoteTurnId,
                                    hostEpoch = event.hostEpoch,
                                ) !is com.kiyori.data.engines.RunJournalTransition.Conflict
                            } else {
                                val corrKey = "${sessionIdInfo?.sessionInstanceId ?: "acp"}:${runId.value}"
                                runJournal.markRunningSessionCorrelated(
                                    runId = runId,
                                    bindingId = plan.bindingId,
                                    remoteThreadId = event.threadId,
                                    localRpcCorrelationId = corrKey,
                                    hostEpoch = event.hostEpoch,
                                ) !is com.kiyori.data.engines.RunJournalTransition.Conflict
                            }
                        } else if (runRepository != null) {
                            runRepository.markRunning(runId, event.threadId, event.remoteTurnId, event.hostEpoch)
                        } else {
                            true
                        }
                        if (markedRunning) {
                            currentPhase = EngineRunPhase.RUNNING
                        }
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = EngineRunPhase.RUNNING,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                        runCatching {
                            emitAuditEvent(
                                plan.engine,
                                plan.chatId,
                                "PROVIDER",
                                "$runtimeLabel 开始回合 · ${event.confirmedModelId ?: plan.modelId} (${plan.permissionPreset.id})",
                                """{"engine":"${plan.engine.value}","model":"${event.confirmedModelId ?: plan.modelId}","permission":"${plan.permissionPreset.id}","webSearch":"${plan.webSearch}","effort":"${(event.confirmedEffortId ?: plan.effortId).orEmpty()}"}""",
                                null,
                            )
                        }
                    }

                    is EngineEvent.TextDelta -> {
                        if (firstOutputAtMillis == null && event.delta.isNotEmpty()) {
                            firstOutputAtMillis = eventNow
                        }
                        projector.appendText(event.itemId, event.delta)
                        pendingBytesSinceCheckpoint += event.delta.length
                        checkpointMessage()
                        updateActivity(plan.chatId) {
                            it.copy(
                                hasAgentTextDelta = true,
                                streamedCharacters = it.streamedCharacters + event.delta.codePointCount(0, event.delta.length),
                                activeStreamingMessageId = event.itemId,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                    }

                    is EngineEvent.ReasoningDelta -> {
                        if (firstOutputAtMillis == null && event.delta.isNotEmpty()) {
                            firstOutputAtMillis = eventNow
                        }
                        projector.appendReasoning(event.itemId, event.delta)
                        reasoningTail.append(event.delta)
                        if (reasoningTail.length > 4000) {
                            reasoningTail.delete(0, reasoningTail.length - 4000)
                        }
                        pendingBytesSinceCheckpoint += event.delta.length
                        checkpointMessage()
                        updateActivity(plan.chatId) {
                            it.copy(
                                reasoningPreview = reasoningTail.toString().takeLast(600),
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                    }

                    is EngineEvent.PlanDelta -> {
                        pendingBytesSinceCheckpoint += event.delta.length
                        updateActivity(plan.chatId) { it.copy(lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.ItemUpsert -> {
                        // Normalize once so history, the live timeline and audit agree on persisted output.
                        val normalized = resolveImageResult(event, plan.chatId, saveGeneratedImage)
                        var indexFailed = false
                        if (normalized.kind == EngineItemKind.IMAGE_GENERATION && normalized.state == "COMPLETED" &&
                            !normalized.imagePath.isNullOrBlank()
                        ) {
                            val imgFile = java.io.File(normalized.imagePath)
                            if (imgFile.isFile && imgFile.canRead() && imgFile.length() > 0L) {
                                val registeredHandle = artifactIndex?.let { index ->
                                    runCatching {
                                        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                        android.graphics.BitmapFactory.decodeFile(imgFile.absolutePath, opts)
                                        val w = opts.outWidth.takeIf { it > 0 }
                                        val h = opts.outHeight.takeIf { it > 0 }
                                        val mime = opts.outMimeType?.takeIf { it.isNotBlank() } ?: "image/png"
                                        java.io.FileInputStream(imgFile).use { stream ->
                                            index.registerStream(
                                                chatId = plan.chatId,
                                                turnKey = "hosted:${runId.value}",
                                                originKey = normalized.itemId,
                                                kind = com.kiyori.capability.engines.ArtifactKind.GENERATED_IMAGE,
                                                declaredMime = mime,
                                                inputStream = stream,
                                                width = w,
                                                height = h,
                                            ).getOrThrow()
                                        }
                                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                                }
                                indexFailed = artifactIndex != null && registeredHandle == null
                                val imgReceipt = com.kiyori.capability.engines.WorkspaceArtifactReceipt(
                                    receiptId = registeredHandle?.artifactId ?: "img_${normalized.itemId}",
                                    chatId = plan.chatId,
                                    runId = runId,
                                    callId = normalized.itemId,
                                    rootKey = "chat_gallery",
                                    rootAlias = "会话图库",
                                    environmentKey = "android",
                                    relativePath = imgFile.name,
                                    fileName = imgFile.name,
                                    action = com.kiyori.capability.engines.WorkspaceArtifactAction.CREATED,
                                    digest = registeredHandle?.sha256.orEmpty(),
                                    sizeBytes = registeredHandle?.byteCount ?: imgFile.length(),
                                    timestampMillis = eventNow,
                                    fileGeneration = imgFile.lastModified(),
                                    isCreate = true,
                                    verifiedReadback = !indexFailed,
                                )
                                runCatching {
                                    onArtifactPersisted?.invoke(
                                        imgReceipt,
                                        assistantMessage.timestamp,
                                        assistantMessage.selectedVariantIndex,
                                    )
                                }
                                recordCommittedArtifact(imgReceipt)
                            }
                        }
                        // A gallery image can still render if indexing failed, but cannot be exported by ID.
                        val item = if (indexFailed) normalized.copy(
                            detailOutput = listOfNotNull(normalized.detailOutput, "ARTIFACT_INDEX_FAILED").joinToString("\n"),
                        ) else normalized
                        when (item.kind) {
                            EngineItemKind.AGENT_MESSAGE -> {
                                if (item.finalText != null) {
                                    projector.calibrateText(item.itemId, item.finalText)
                                    checkpointMessage(force = true)
                                }
                            }
                            EngineItemKind.REASONING_SUMMARY -> {
                                if (item.state == "COMPLETED") {
                                    projector.finishReasoning(item.itemId, item.finalText)
                                    checkpointMessage(force = true)
                                }
                            }
                            EngineItemKind.WEB_SEARCH,
                            EngineItemKind.COMMAND_EXECUTION,
                            EngineItemKind.FILE_CHANGE,
                            EngineItemKind.MCP_TOOL,
                            EngineItemKind.DYNAMIC_TOOL,
                            EngineItemKind.IMAGE_GENERATION,
                            EngineItemKind.IMAGE_VIEW,
                            EngineItemKind.AUTO_APPROVAL_REVIEW,
                            EngineItemKind.COLLAB_AGENT -> {
                                val resolvedToolName = item.toolName ?: when (item.kind) {
                                    EngineItemKind.WEB_SEARCH -> "openai_web_search"
                                    EngineItemKind.COMMAND_EXECUTION -> "codex_exec"
                                    EngineItemKind.FILE_CHANGE -> "apply_file"
                                    EngineItemKind.IMAGE_GENERATION -> "codex_image_gen"
                                    EngineItemKind.IMAGE_VIEW -> "codex_image_view"
                                    EngineItemKind.AUTO_APPROVAL_REVIEW -> "codex_auto_review"
                                    EngineItemKind.COLLAB_AGENT -> "codex_subagent"
                                    else -> if (plan.engine == com.kiyori.capability.engines.EngineId.CODEX) "codex_tool" else "acp_tool"
                                }
                                val paramKey = when (item.kind) {
                                    EngineItemKind.WEB_SEARCH -> "query"
                                    EngineItemKind.COMMAND_EXECUTION -> "command"
                                    EngineItemKind.FILE_CHANGE -> "path"
                                    else -> "input"
                                }
                                projector.upsertTool(
                                    itemId = item.itemId,
                                    toolName = resolvedToolName,
                                    paramKey = paramKey,
                                    input = item.detailInput ?: item.safeSummary,
                                    output = item.detailOutput,
                                    state = item.state,
                                    imagePath = item.imagePath,
                                )
                                checkpointMessage(force = true)
                                if ((item.state == "COMPLETED" || item.state == "FAILED") &&
                                    auditedTerminalItemIds.add(item.itemId)
                                ) {
                                    val cleanSummary = item.safeSummary.trim()
                                    val auditSummary = if (cleanSummary.isEmpty() ||
                                        cleanSummary.equals(resolvedToolName, ignoreCase = true)
                                    ) {
                                        resolvedToolName
                                    } else {
                                        "$resolvedToolName · $cleanSummary"
                                    }
                                    runCatching {
                                        emitAuditEvent(
                                            plan.engine,
                                            plan.chatId,
                                            "TOOL",
                                            auditSummary,
                                            item.detailOutput?.take(1500),
                                            item.state,
                                        )
                                    }
                                }
                            }
                            EngineItemKind.CONTEXT_COMPACTION -> {
                                // Canonical completion & note emission is handled by EngineEvent.ContextCompacted
                                // to avoid writing duplicate notes when legacy thread/compacted also arrives.
                                Unit
                            }
                            else -> Unit
                        }
                        runRepository?.upsertItem(runId, item.itemId, item.kind, item.state, item.safeSummary)
                        // Extract verified saved-file receipt cue for the honest post-save status strip.
                        val savedFileInfo = extractSavedFileReceiptCue(item)
                        updateActivity(plan.chatId) { current ->
                            val existingIndex = current.items.indexOfFirst { it.itemId == item.itemId }
                            val existing = if (existingIndex >= 0) current.items[existingIndex] else null
                            // Never let a late IN_PROGRESS overwrite a terminal item state, and preserve first-appearance order!
                            val mergedState = if (existing != null && existing.isTerminalState && item.state !in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES) {
                                existing.state
                            } else {
                                item.state
                            }
                            val mergedItem = EngineActivityItemSnapshot(
                                itemId = item.itemId,
                                kind = item.kind,
                                state = mergedState,
                                summary = item.safeSummary,
                                toolName = item.toolName ?: existing?.toolName,
                                detailInput = item.detailInput ?: existing?.detailInput,
                                detailOutput = item.detailOutput ?: existing?.detailOutput,
                                imagePath = item.imagePath ?: existing?.imagePath,
                                hostOutcome = existing?.hostOutcome ?: if (item.kind == EngineItemKind.DYNAMIC_TOOL && mergedState in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES) mergedState else null,
                                remoteOutcome = if (mergedState in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES) mergedState else existing?.remoteOutcome,
                            )
                            val updatedItems = if (existingIndex >= 0) {
                                current.items.toMutableList().apply { this[existingIndex] = mergedItem }
                            } else {
                                current.items + mergedItem
                            }
                            val meaningful = existing == null || existing.state != mergedState || item.finalText != null
                            // Clear active streaming message id when transitioning into a tool or finishing the message.
                            val nextStreamingId = when {
                                item.kind == EngineItemKind.AGENT_MESSAGE && mergedState in EngineActivityItemSnapshot.TERMINAL_ITEM_STATES -> null
                                item.kind != EngineItemKind.AGENT_MESSAGE && mergedState == "IN_PROGRESS" -> null
                                else -> current.activeStreamingMessageId
                            }
                            current.copy(
                                items = updatedItems,
                                activeStreamingMessageId = nextStreamingId,
                                hasAgentTextDelta = nextStreamingId != null,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = if (meaningful) eventNow else current.lastMeaningfulProgressAtMillis,
                                lastMeaningfulProgressElapsedMs = if (meaningful) eventElapsed else current.lastMeaningfulProgressElapsedMs,
                                lastSavedFileName = savedFileInfo?.first ?: current.lastSavedFileName,
                                lastSavedFileBytes = savedFileInfo?.second ?: current.lastSavedFileBytes,
                            )
                        }
                    }

                    is EngineEvent.PlanChanged -> {
                        updateActivity(plan.chatId) { it.copy(planSteps = event.steps, lastEventAtMillis = eventNow) }
                        runCatching { onPlanUpdated(plan.chatId, event.steps) }
                    }

                    is EngineEvent.ContextCompacted -> {
                        val noteKey = event.itemId?.takeIf { it.isNotBlank() } ?: "compact_$eventNow"
                        val label = when (event.origin) {
                            com.kiyori.capability.engines.EngineCompactionOrigin.MANUAL -> "手动压缩上下文已完成"
                            com.kiyori.capability.engines.EngineCompactionOrigin.AUTO -> "引擎自动压缩上下文已完成"
                            com.kiyori.capability.engines.EngineCompactionOrigin.UNKNOWN -> event.summary.ifBlank { "上下文压缩已完成" }
                        }
                        projector.appendNote(noteKey, "> ♻️ $label")
                        checkpointMessage(force = true)
                        val usageBefore = _activityByChat.value[plan.chatId]?.usage
                        updateActivity(plan.chatId) { current ->
                            current.copy(
                                usage = current.usage?.copy(isPreCompaction = true),
                                lastEventAtMillis = eventNow,
                            )
                        }
                        runCatching { bindingRepository?.markCompacted(plan.bindingId, event.origin.name, eventNow) }
                        runCatching { onCompactionObserved(plan.chatId, plan.bindingId.value, event.origin, label, usageBefore) }
                        runCatching { emitAuditEvent(plan.engine, plan.chatId, "COMPACTION", label, null, "COMPLETED") }
                    }

                    is EngineEvent.ApprovalRequested -> {
                        val enq = pendingInteractions.enqueue(plan.chatId, event.request)
                        if (enq is InteractionEnqueueResult.Enqueued) {
                            val queueList = pendingInteractions.entriesForChat(plan.chatId).map { it.request }
                            val isBlocking = event.request.payload?.isBlocking != false
                            if (isBlocking) {
                                currentPhase = EngineRunPhase.WAITING_APPROVAL
                                checkpointMessage(force = true)
                                runRepository?.transitionPhase(runId, EngineRunPhase.RUNNING, EngineRunPhase.WAITING_APPROVAL)
                            }
                            updateActivity(plan.chatId) {
                                it.copy(
                                    phase = if (isBlocking) EngineRunPhase.WAITING_APPROVAL else it.phase,
                                    pendingApproval = queueList.firstOrNull(),
                                    pendingApprovals = queueList,
                                    lastEventAtMillis = eventNow,
                                    lastMeaningfulProgressAtMillis = eventNow,
                                    lastMeaningfulProgressElapsedMs = eventElapsed,
                                )
                            }
                            runCatching {
                                emitAuditEvent(
                                    plan.engine,
                                    plan.chatId,
                                    "TOOL",
                                    "$runtimeLabel 请求交互: ${event.request.summary}",
                                    event.request.affectedPaths.joinToString("\n").takeIf { it.isNotBlank() },
                                    null,
                                )
                            }
                        }
                    }

                    is EngineEvent.ApprovalCleared -> {
                        pendingInteractions.markResolvedByRpcId(plan.chatId, event.hostEpoch, event.rpcId)
                        val queueList = pendingInteractions.entriesForChat(plan.chatId).map { it.request }
                        if (queueList.isEmpty()) {
                            currentPhase = EngineRunPhase.RUNNING
                            runRepository?.transitionPhase(runId, EngineRunPhase.WAITING_APPROVAL, EngineRunPhase.RUNNING)
                        }
                        updateActivity(plan.chatId) { current ->
                            current.copy(
                                phase = if (queueList.isEmpty()) EngineRunPhase.RUNNING else EngineRunPhase.WAITING_APPROVAL,
                                pendingApproval = queueList.firstOrNull(),
                                pendingApprovals = queueList,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                    }

                    is EngineEvent.ToolProgress -> {
                        if (!event.outputDelta.isNullOrEmpty()) {
                            projector.appendToolOutput(event.itemId, event.outputDelta)
                            terminalTail.append(event.outputDelta)
                            if (terminalTail.length > MAX_TERMINAL_TAIL_CHARS) {
                                terminalTail.delete(0, terminalTail.length - MAX_TERMINAL_TAIL_CHARS)
                            }
                            pendingBytesSinceCheckpoint += event.outputDelta.length
                            checkpointMessage()
                        }
                        updateActivity(plan.chatId) {
                            it.copy(
                                terminalOutputTail = terminalTail.toString(),
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = if (!event.outputDelta.isNullOrEmpty()) eventNow else it.lastMeaningfulProgressAtMillis,
                            )
                        }
                    }

                    is EngineEvent.DiffReady -> {
                        updateActivity(plan.chatId) {
                            it.copy(diffFiles = event.affectedFiles, lastEventAtMillis = eventNow)
                        }
                    }

                    is EngineEvent.UsageObserved -> {
                        updateActivity(plan.chatId) { current ->
                            val prev = current.usage
                            val incoming = event.usage
                            // Preserve previously observed modelContextWindow when a partial delta omits it.
                            val merged = if (incoming.isTurnUsage) {
                                incoming.withTurnTotals(usageBeforeTurn).copy(
                                    // A billing-only final is not a new measurement of the context.
                                    contextUsedTokens = incoming.contextUsedTokens ?: prev?.contextUsedTokens,
                                    modelContextWindow = incoming.modelContextWindow ?: prev?.modelContextWindow,
                                )
                            } else incoming.copy(
                                modelContextWindow = incoming.modelContextWindow?.takeIf { it > 0L }
                                    ?: prev?.modelContextWindow?.takeIf { it > 0L },
                                isPreCompaction = false,
                            )
                            current.copy(
                                usage = merged,
                                usageObservedThisTurn = current.usageObservedThisTurn || incoming.lastTokens != null ||
                                    incoming.lastInputTokens != null || incoming.lastOutputTokens != null,
                                contextObservedThisTurn = current.contextObservedThisTurn || incoming.contextUsedTokens != null,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                    }

                    is EngineEvent.BudgetUpdated -> {
                        updateActivity(plan.chatId) {
                            it.copy(
                                budgetLimit = event.limit,
                                budgetUsed = event.used,
                                budgetReserved = event.reserved,
                                budgetOrdinaryRemaining = event.ordinaryRemaining,
                                budgetHardRemaining = event.hardRemaining,
                                budgetPhase = event.phase,
                                lastEventAtMillis = eventNow,
                            )
                        }
                    }

                    is EngineEvent.ArtifactCommitted -> {
                        updateActivity(plan.chatId) {
                            it.copy(
                                artifactReceipts = (it.artifactReceipts + event.receipt).takeLast(32),
                                lastSavedFileName = event.receipt.fileName,
                                lastSavedFileBytes = event.receipt.sizeBytes,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                    }

                    is EngineEvent.Terminal -> {
                        val settlement = settlementCoordinator.settle(
                            runId = runId,
                            expectedPhase = currentPhase,
                            status = event.status,
                            source = SettlementSource.LIVE_NOTIFICATION,
                            errorCode = event.errorCode,
                            messageTimestamp = assistantMessage.timestamp,
                        )
                        if (runJournal == null) {
                            val nextPhase = settlement.phase
                            val casOk = runRepository?.transitionPhase(
                                runId = runId,
                                expectedPhase = currentPhase,
                                nextPhase = nextPhase,
                                terminalCode = event.errorCode,
                                messageTimestamp = assistantMessage.timestamp,
                            )
                            if (casOk == false) {
                                val persisted = runRepository.getRun(runId)
                                val alreadySame = persisted?.phase == nextPhase.name
                                if (!alreadySame) {
                                    terminalStatus = EngineTerminalStatus.UNCERTAIN
                                    currentPhase = EngineRunPhase.UNCERTAIN
                                } else {
                                    terminalStatus = settlement.status
                                    currentPhase = nextPhase
                                }
                            } else {
                                terminalStatus = settlement.status
                                currentPhase = nextPhase
                            }
                        } else {
                            terminalStatus = settlement.status
                            currentPhase = settlement.phase
                        }
                        pendingInteractions.clearChat(plan.chatId)
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = currentPhase,
                                stopping = false,
                                stoppingOutcome = null,
                                pendingApproval = null,
                                pendingApprovals = emptyList(),
                                approvalErrorCode = null,
                                activeStreamingMessageId = null,
                                hasAgentTextDelta = false,
                                errorCode = settlement.errorCode ?: event.errorCode,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                                lastMeaningfulProgressElapsedMs = eventElapsed,
                            )
                        }
                        runCatching {
                            emitAuditEvent(
                                plan.engine,
                                plan.chatId,
                                if (terminalStatus == EngineTerminalStatus.FAILED) "ERROR" else "PROVIDER",
                                "$runtimeLabel 回合结束: ${terminalStatus?.name ?: event.status.name}" +
                                    ((settlement.errorCode ?: event.errorCode)?.let { " ($it)" } ?: ""),
                                event.safeMessage,
                                (terminalStatus ?: event.status).name,
                            )
                        }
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
            finalState = when (terminalStatus) {
                EngineTerminalStatus.COMPLETED -> InputProcessingState.Completed
                EngineTerminalStatus.INTERRUPTED -> InputProcessingState.Idle
                else -> InputProcessingState.Error(_activityByChat.value[plan.chatId]?.errorCode ?: "CODEX_TURN_INCOMPLETE")
            }
        } catch (cancelled: CancellationException) {
            closeReason = CloseReason.USER_STOP
            throw cancelled
        } catch (error: Exception) {
            // Never expose exception text, filesystem paths, or Binder payloads. Keep the
            // failed stage even when an OEM returns an unrecognized service exception.
            val reason = error.message?.takeIf { it in SAFE_ERROR_CODES } ?: when {
                plan.engine != com.kiyori.capability.engines.EngineId.ANTIGRAVITY -> "ENGINE_TURN_FAILED"
                openingSession -> "ANTIGRAVITY_OPEN_FAILED"
                currentPhase == EngineRunPhase.PREPARED -> "ANTIGRAVITY_PREPARE_FAILED"
                else -> "ANTIGRAVITY_SESSION_FAILED"
            }
            failureCode = reason
            updateActivity(plan.chatId) { it.copy(errorCode = reason) }
            finalState = InputProcessingState.Error(reason)
        } finally {
            withContext(NonCancellable) {
                try {
                    activeSessions.computeIfPresent(plan.chatId) { _, existing ->
                        if (existing.runId == runId) null else existing
                    }
                    pendingInteractions.clearChat(plan.chatId)
                    waiting.remove(plan.chatId, slot)
                    runCatching { session?.close(closeReason) }
                    arbiterLease?.let { lease -> runCatching { sessionArbiter?.release(lease) } }
                    if (ownsGate) gate.unlock(slot)
                    if (terminalStatus == null) {
                        // S07: Route abnormal cleanup through the SAME shared RunSettlementCoordinator
                        // instead of bypassing CAS directly to runRepository.
                        val fallbackStatus = if (currentPhase == EngineRunPhase.PREPARED && closeReason == CloseReason.USER_STOP) {
                            EngineTerminalStatus.INTERRUPTED
                        } else if (currentPhase == EngineRunPhase.PREPARED) {
                            EngineTerminalStatus.FAILED
                        } else {
                            EngineTerminalStatus.UNCERTAIN
                        }
                        val settled = runCatching {
                            settlementCoordinator.settle(
                                runId = runId,
                                expectedPhase = currentPhase,
                                status = fallbackStatus,
                                source = SettlementSource.DISCONNECT,
                                errorCode = failureCode ?: "SESSION_ENDED",
                            )
                        }.getOrNull()
                        terminalStatus = settled?.status ?: fallbackStatus
                        val effectivePhase = settled?.phase ?: when (fallbackStatus) {
                            EngineTerminalStatus.INTERRUPTED -> EngineRunPhase.INTERRUPTED
                            EngineTerminalStatus.FAILED -> EngineRunPhase.FAILED
                            else -> EngineRunPhase.UNCERTAIN
                        }
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = effectivePhase,
                                stopping = false,
                                queued = false,
                                pendingApproval = null,
                                approvalErrorCode = null,
                                activeStreamingMessageId = null,
                                hasAgentTextDelta = false,
                            )
                        }
                        if (runJournal == null) {
                            runCatching {
                                runRepository?.transitionPhase(runId, currentPhase, effectivePhase, terminalCode = failureCode ?: "SESSION_ENDED")
                            }
                        }
                        runCatching {
                            runRepository?.expireUnclaimedActions(runId, "SESSION_ENDED")
                        }
                    }
                    settlementCoordinator.forget(runId)
                    // Close the stream before rendering. Cancellation must also save the throttled tail.
                    val target = allocatedAssistantMessage
                    val settledNow = clockMillis()
                    val latestUsage = _activityByChat.value[plan.chatId]?.takeIf { it.runId == runId }?.usage
                    if (target != null) {
                        try {
                            sinkMutex.withLock {
                                val text = projector.render(finalize = true, terminalStatus = terminalStatus)
                                val firstOutput = firstOutputAtMillis
                                val waitMs = if (firstOutput != null) {
                                    (firstOutput - turnStartedAtMillis).coerceAtLeast(0L)
                                } else {
                                    (settledNow - turnStartedAtMillis).coerceAtLeast(0L)
                                }
                                val outputMs = if (firstOutput != null) {
                                    (settledNow - firstOutput).coerceAtLeast(0L)
                                } else {
                                    0L
                                }
                                val turnIn = latestUsage?.lastInputTokens
                                val turnOut = latestUsage?.lastOutputTokens
                                val turnCacheRead = latestUsage?.lastCachedInputTokens
                                val turnCacheWrite = latestUsage?.lastCacheWriteTokens
                                val turnReasoning = latestUsage?.lastReasoningOutputTokens
                                val hasReportedUsage = turnIn != null || turnOut != null || latestUsage?.lastTokens != null
                                val hasReportedCache = turnCacheRead != null || turnCacheWrite != null
                                if (text.isNotEmpty()) {
                                    val enriched = target.copy(
                                        content = text,
                                        sentAt = turnStartedAtMillis,
                                        waitDurationMs = waitMs,
                                        outputDurationMs = outputMs,
                                        completedAt = settledNow,
                                        inputTokens = turnIn?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: target.inputTokens,
                                        outputTokens = turnOut?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: target.outputTokens,
                                        cachedInputTokens = turnCacheRead?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: target.cachedInputTokens,
                                        providerRequestCount = if (hasReportedUsage) 1 else target.providerRequestCount,
                                        providerUsageRequestCount = if (hasReportedUsage) 1 else target.providerUsageRequestCount,
                                        providerCacheMetricRequestCount = if (hasReportedUsage && hasReportedCache) 1 else target.providerCacheMetricRequestCount,
                                        providerTotalInputTokens = turnIn ?: target.providerTotalInputTokens,
                                        providerUncachedInputTokens = if (turnIn != null) {
                                            (turnIn - (turnCacheRead ?: 0L) - (turnCacheWrite ?: 0L)).coerceAtLeast(0L)
                                        } else target.providerUncachedInputTokens,
                                        providerCacheReadTokens = turnCacheRead ?: target.providerCacheReadTokens,
                                        providerCacheWriteTokens = turnCacheWrite ?: target.providerCacheWriteTokens,
                                        providerOutputTokens = turnOut ?: target.providerOutputTokens,
                                        providerReasoningTokens = turnReasoning ?: target.providerReasoningTokens,
                                        providerReasoningMetricRequestCount = if (turnReasoning != null) 1 else target.providerReasoningMetricRequestCount,
                                        providerCacheWriteMetricRequestCount = if (turnCacheWrite != null) 1 else target.providerCacheWriteMetricRequestCount,
                                        providerCacheMetricPromptTokens = if (hasReportedCache && turnIn != null) turnIn else target.providerCacheMetricPromptTokens,
                                    )
                                    if (enriched != published) {
                                        publicationPort.updateAssistantMessage(plan.chatId, enriched)
                                        published = enriched
                                    }
                                }
                            }
                        } catch (_: Exception) {
                            // A receipt may only reference a checkpoint the publication port accepted.
                            updateActivity(plan.chatId) { it.copy(errorCode = it.errorCode ?: "MESSAGE_STORAGE_FAILED") }
                            finalState = InputProcessingState.Error("MESSAGE_STORAGE_FAILED")
                        }
                    }
                    runCatching { onTurnSettled(plan.chatId, plan.engine, terminalStatus) }
                    publicationPort.updateInputProcessingState(plan.chatId, finalState)
                } finally {
                    publicationPort.publishFinalReceipt(receipt, finalState, published?.takeIf { it.content.isNotEmpty() })
                }
            }
        }
    }

    private fun publishActivity(snapshot: EngineActivitySnapshot) {
        _activityByChat.update { map -> map + (snapshot.chatId to snapshot) }
    }

    private fun updateActivity(chatId: String, transform: (EngineActivitySnapshot) -> EngineActivitySnapshot) {
        _activityByChat.update { map ->
            val current = map[chatId] ?: return@update map
            map + (chatId to transform(current))
        }
    }

    private fun extractSavedFileReceiptCue(item: EngineEvent.ItemUpsert): Pair<String, Long?>? {
        if (item.state != "COMPLETED") return null
        val tool = item.toolName ?: return null
        if (tool !in setOf("kiyori_fs_write", "kiyori_fs_edit", "kiyori_fs_write_commit")) return null
        val out = item.detailOutput?.trim() ?: return null
        if (!out.startsWith("{")) return null
        return runCatching {
            val obj = org.json.JSONObject(out)
            if (!obj.optBoolean("written", false)) return@runCatching null
            val path = obj.optString("path").ifBlank { obj.optString("absolutePath") }.trim()
            if (path.isEmpty()) return@runCatching null
            val fileName = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
            val bytes = if (obj.has("sizeBytes") && !obj.isNull("sizeBytes")) obj.optLong("sizeBytes") else null
            fileName to bytes
        }.getOrNull()
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val CHECKPOINT_INTERVAL_MS = 500L
        private const val CHECKPOINT_CHAR_THRESHOLD = 8 * 1024
        private const val MAX_TERMINAL_TAIL_CHARS = 64 * 1024
        private val SAFE_ERROR_CODES = setOf(
            "CODE_HOST_FAILED",
            "CODEX_MANAGED_SIGN_IN_REQUIRED",
            "CODEX_UPDATE_REQUIRED",
            "CODEX_MODEL_CHANGED",
            "CODEX_AUTH_FAILED",
            "CODEX_RUNTIME_BUSY",
            "CODEX_BINARY_UNAVAILABLE",
            "BINDING_CHANGED",
            "BIND_SERVICE_FAILED",
            "BIND_REJECTED",
            "BIND_TIMEOUT",
            "HELLO_TIMEOUT",
            "BIND_PERMISSION_DENIED",
            "COMPANION_PACKAGE_NOT_FOUND",
            "AUTH_PIPE_WRITE_FAILED",
            "TOOL_REPLY_FLUSH_FAILED",
            "CODEX_PIPE_DISCONNECTED",
            "CODEX_IDLE_STALL_TIMEOUT",
            "START_INTENT_PERSIST_FAILED",
            "FAST_UNAVAILABLE",
            "CALL_BUDGET_EXHAUSTED",
            "DSH_SESSION_UNAVAILABLE",
            "ACP_SESSION_FAILED",
            "ACP_MODEL_UNAVAILABLE",
            "ACP_MODEL_MISMATCH",
            "ACP_EFFORT_UNAVAILABLE",
            "ACP_EFFORT_MISMATCH",
            "ACP_RESUME_UNSUPPORTED",
            "ACP_MAX_TOKENS",
            "ACP_MAX_TURN_REQUESTS",
            "ACP_REFUSAL",
            "ANTIGRAVITY_SESSION_UNSUPPORTED",
            "ANTIGRAVITY_AUTH_REQUIRED",
            "ANTIGRAVITY_OPEN_FAILED",
            "ANTIGRAVITY_BIND_FAILED",
            "ANTIGRAVITY_INSTALLATION_INVALID",
            "ANTIGRAVITY_RELAY_FAILED",
            "ANTIGRAVITY_HANDSHAKE_INVALID",
            "ANTIGRAVITY_WORKSPACE_FAILED",
            "ANTIGRAVITY_PIPE_FAILED",
            "HOST_EPOCH_MISMATCH",
            "IDENTITY_EPOCH_MISMATCH",
            "AUTH_REQUIRED",
            "BINARY_NOT_BUNDLED",
            "PROCESS_LAUNCH_FAILED",
            "CLIENT_DEAD",
            "RUNTIME_BUSY",
            "SESSION_CONTAMINATED",
        )
    }
}

internal suspend fun resolveImageResult(
    item: EngineEvent.ItemUpsert,
    chatId: String,
    save: suspend (String, String) -> String?,
): EngineEvent.ItemUpsert {
    if (item.kind == EngineItemKind.IMAGE_VIEW) return item.copy(imagePath = null, imageBase64 = null)
    if (item.kind != EngineItemKind.IMAGE_GENERATION || item.state != "COMPLETED") return item
    if (item.toolName == "codex_image_view") return item.copy(imagePath = null, imageBase64 = null)
    val path = when {
        !item.imageBase64.isNullOrBlank() -> try {
            save(chatId, item.imageBase64)?.takeIf { it.isNotBlank() }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        item.toolName != "codex_image_gen" && !item.imagePath.isNullOrBlank() &&
            java.io.File(item.imagePath).canRead() -> item.imagePath
        else -> null
    }
    return if (path != null) item.copy(imagePath = path, imageBase64 = null)
    else item.copy(
        state = "FAILED", imagePath = null, imageBase64 = null,
        safeSummary = "图片未保存", detailOutput = "未收到可保存的图片，请检查生成结果",
    )
}
