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
    val terminalOutputTail: String = "",
    val reasoningPreview: String = "",
    val diffFiles: List<String> = emptyList(),
    val usage: EngineUsageReport? = null,
    val steerCount: Int = 0,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val lastEventAtMillis: Long = System.currentTimeMillis(),
    val errorCode: String? = null,
    val lastMeaningfulProgressAtMillis: Long = lastEventAtMillis,
    val hasAgentTextDelta: Boolean = false,
    val lastSavedFileName: String? = null,
    val lastSavedFileBytes: Long? = null,
    val stoppingOutcome: String? = null,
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
    private val saveUsage: suspend (TurnPlan, EngineUsageReport, Long) -> Unit = { _, _, _ -> },
    private val onPlanUpdated: suspend (String, List<EnginePlanStep>) -> Unit = { _, _ -> },
    private val onAuditEvent: suspend (String, String, String, String?, String?) -> Unit = { _, _, _, _, _ -> },
    private val saveGeneratedImage: suspend (String, String) -> String? = { _, _ -> null },
    private val onCompactionObserved: suspend (String, String?, com.kiyori.capability.engines.EngineCompactionOrigin, String?, EngineUsageReport?) -> Unit = { _, _, _, _, _ -> },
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

    fun dismissTerminalActivity(chatId: String) {
        _activityByChat.update { map ->
            val current = map[chatId] ?: return@update map
            if (current.phase.isTerminal) map - chatId else map
        }
    }

    fun hasActiveRun(chatId: String): Boolean = activeSessions.containsKey(chatId) || waiting.containsKey(chatId)

    fun isRunningLive(chatId: String): Boolean = activeSessions.containsKey(chatId)

    suspend fun steer(chatId: String, text: String): Boolean {
        val active = activeSessions[chatId] ?: return false
        val ok = active.session.steer(active.runId, text)
        if (ok) {
            updateActivity(chatId) { it.copy(steerCount = it.steerCount + 1, lastEventAtMillis = clockMillis()) }
            runCatching { onAuditEvent(chatId, "MESSAGE", "Codex 实时引导指令", text.take(500), null) }
        }
        return ok
    }

    suspend fun compactActiveThread(chatId: String): Boolean {
        val active = activeSessions[chatId] ?: return false
        val ok = active.session.compactThread()
        if (ok) {
            runCatching { onAuditEvent(chatId, "COMPACTION", "已请求压缩 Codex 会话上下文", null, null) }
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
        val projector = CodexMessageProjector()
        // Serialize all sink mutations and checkpoints across Codex reader & async dynamic-tool
        // coroutines so projector/StringBuilder/message updates never race or throw CME.
        val sinkMutex = kotlinx.coroutines.sync.Mutex()
        val terminalTail = StringBuilder()
        val reasoningTail = StringBuilder()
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
                    managedLoginId = plan.managedLoginId,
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

            suspend fun checkpointMessage(force: Boolean = false, finalize: Boolean = false) {
                val nowMs = clockMillis()
                if (!force && nowMs - lastPersistMillis < CHECKPOINT_INTERVAL_MS &&
                    pendingBytesSinceCheckpoint < CHECKPOINT_CHAR_THRESHOLD
                ) {
                    return
                }
                val rendered = projector.render(finalize = finalize)
                if (rendered.isNotEmpty()) {
                    assistantMessage = assistantMessage.copy(content = rendered)
                    publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
                    lastPersistMillis = nowMs
                    pendingBytesSinceCheckpoint = 0
                }
            }

            val sink = EngineEventSink { event ->
                sinkMutex.withLock {
                val eventNow = clockMillis()
                when (event) {
                    is EngineEvent.Started -> {
                        currentPhase = EngineRunPhase.RUNNING
                        bindingRepository?.attachRemoteThread(
                            bindingId = plan.bindingId,
                            remoteThreadId = event.threadId,
                            confirmedModelId = event.confirmedModelId ?: plan.modelId,
                            confirmedEffortId = event.confirmedEffortId ?: plan.effortId,
                            toolDeclarationFingerprint = plan.toolDeclarationFingerprint.takeIf { it.isNotBlank() },
                        )
                        val runStarted = runRepository?.markRunning(runId, event.threadId, event.remoteTurnId, event.hostEpoch)
                        if (runStarted == false) {
                            runRepository?.transitionPhase(runId, currentPhase, EngineRunPhase.RUNNING)
                        }
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = EngineRunPhase.RUNNING,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                            )
                        }
                        runCatching {
                            val engineLabel = when (plan.engine) {
                                com.kiyori.capability.engines.EngineId.DEEPSEEK_HARNESS -> "DeepSeek Harness"
                                com.kiyori.capability.engines.EngineId.CODEX -> "Codex"
                                else -> plan.engine.value
                            }
                            onAuditEvent(
                                plan.chatId,
                                "PROVIDER",
                                "$engineLabel 开始回合 · ${event.confirmedModelId ?: plan.modelId} (${plan.permissionPreset.id})",
                                """{"engine":"${plan.engine.value}","model":"${event.confirmedModelId ?: plan.modelId}","permission":"${plan.permissionPreset.id}","webSearch":"${plan.webSearch}","effort":"${(event.confirmedEffortId ?: plan.effortId).orEmpty()}"}""",
                                null,
                            )
                        }
                    }

                    is EngineEvent.TextDelta -> {
                        projector.appendText(event.itemId, event.delta)
                        pendingBytesSinceCheckpoint += event.delta.length
                        checkpointMessage()
                        updateActivity(plan.chatId) {
                            it.copy(
                                hasAgentTextDelta = true,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                            )
                        }
                    }

                    is EngineEvent.ReasoningDelta -> {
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
                            )
                        }
                    }

                    is EngineEvent.PlanDelta -> {
                        pendingBytesSinceCheckpoint += event.delta.length
                        updateActivity(plan.chatId) { it.copy(lastEventAtMillis = eventNow) }
                    }

                    is EngineEvent.ItemUpsert -> {
                        // Normalize once so history, the live timeline and audit agree on persisted output.
                        val item = resolveImageResult(event, plan.chatId, saveGeneratedImage)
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
                                    else -> "codex_tool"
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
                                if (item.state == "COMPLETED" || item.state == "FAILED") {
                                    runCatching {
                                        onAuditEvent(
                                            plan.chatId,
                                            "TOOL",
                                            "$resolvedToolName · ${item.safeSummary}",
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
                            current.copy(
                                items = updatedItems,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = if (meaningful) eventNow else current.lastMeaningfulProgressAtMillis,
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
                        runCatching { onAuditEvent(plan.chatId, "COMPACTION", label, null, "COMPLETED") }
                    }

                    is EngineEvent.ApprovalRequested -> {
                        currentPhase = EngineRunPhase.WAITING_APPROVAL
                        // Checkpoint visible text immediately before entering approval wait.
                        checkpointMessage(force = true)
                        runRepository?.transitionPhase(runId, EngineRunPhase.RUNNING, EngineRunPhase.WAITING_APPROVAL)
                        updateActivity(plan.chatId) {
                            it.copy(
                                phase = EngineRunPhase.WAITING_APPROVAL,
                                pendingApproval = event.request,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                            )
                        }
                        runCatching {
                            onAuditEvent(
                                plan.chatId,
                                "TOOL",
                                "Codex 请求审批: ${event.request.summary}",
                                event.request.affectedPaths.joinToString("\n").takeIf { it.isNotBlank() },
                                null,
                            )
                        }
                    }

                    is EngineEvent.ApprovalCleared -> {
                        currentPhase = EngineRunPhase.RUNNING
                        runRepository?.transitionPhase(runId, EngineRunPhase.WAITING_APPROVAL, EngineRunPhase.RUNNING)
                        updateActivity(plan.chatId) { current ->
                            val cleared = if (current.pendingApproval?.rpcId == event.rpcId) null else current.pendingApproval
                            current.copy(
                                phase = EngineRunPhase.RUNNING,
                                pendingApproval = cleared,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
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
                                stoppingOutcome = null,
                                pendingApproval = null,
                                errorCode = event.errorCode,
                                lastEventAtMillis = eventNow,
                                lastMeaningfulProgressAtMillis = eventNow,
                            )
                        }
                        runCatching {
                            onAuditEvent(
                                plan.chatId,
                                if (event.status == EngineTerminalStatus.FAILED) "ERROR" else "PROVIDER",
                                "Codex 回合结束: ${event.status.name}" + (event.errorCode?.let { " ($it)" } ?: ""),
                                event.safeMessage,
                                event.status.name,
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
            sinkMutex.withLock {
                val finalText = projector.render(finalize = true, terminalStatus = terminalStatus)
                assistantMessage = assistantMessage.copy(content = finalText)
                if (finalText.isNotEmpty()) {
                    publicationPort.updateAssistantMessage(plan.chatId, assistantMessage.also { published = it })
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
            val reason = error.message?.takeIf {
                it in setOf("CODE_HOST_FAILED", "CODEX_MANAGED_SIGN_IN_REQUIRED", "CODEX_UPDATE_REQUIRED", "CODEX_MODEL_CHANGED", "CODEX_AUTH_FAILED", "CODEX_RUNTIME_BUSY", "CODEX_BINARY_UNAVAILABLE", "BINDING_CHANGED",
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
