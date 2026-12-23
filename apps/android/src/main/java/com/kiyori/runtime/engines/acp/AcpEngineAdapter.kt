package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.AdmittedRun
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
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.InterruptAckState
import com.kiyori.capability.engines.InterruptReceipt
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.engines.UserDecision
import com.kiyori.platform.engines.acp.AcpAgentCapabilities
import com.kiyori.platform.engines.acp.AcpClientCapabilities
import com.kiyori.platform.engines.acp.AcpConfigOption
import com.kiyori.platform.engines.acp.AcpConnection
import com.kiyori.platform.engines.acp.AcpDisconnectedException
import com.kiyori.platform.engines.acp.AcpPermissionRequest
import com.kiyori.platform.engines.acp.AcpSessionClient
import com.kiyori.platform.engines.acp.AcpStdioTransport
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject

/**
 * Generic ACP v1 [EngineAdapter] for external Agent Client Protocol compliant CLIs.
 *
 * Security & rollout posture:
 * - `productionVisible = false` by default until a verified trusted runtime host + CLI exist.
 * - Default client capabilities advertise NO phone file write (`writeTextFile = false`) and
 *   NO phone terminal (`terminal = false`), rejecting inbound `fs/` and `terminal/` requests.
 * - Projects `session/update` notifications and `session/request_permission` requests cleanly
 *   into Kiyori's unified [EngineEvent] stream.
 */
class AcpEngineAdapter(
    private val engineId: EngineId = EngineId("acp"),
    private val runtimeId: RuntimeId = RuntimeId("acp_stdio"),
    private val productionVisible: Boolean = false,
    private val transportFactory: suspend () -> AcpStdioTransport?,
    private val clientVersion: String = "0.1.0",
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : EngineAdapter {
    override val descriptor: EngineDescriptor = EngineDescriptor(
        id = engineId,
        runtimeId = runtimeId,
        builtIn = false,
        productionVisible = productionVisible,
        supportsUninstall = false,
        defaultMaxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
    )

    override suspend fun inspect(input: ProbeInput): CapabilitySnapshot {
        val now = clockMillis()
        val transport = runCatching { transportFactory() }.getOrNull()
        if (transport == null) {
            return unavailableSnapshot(now, RuntimeInstallState.NOT_INSTALLED, "ACP_RUNTIME_NOT_CONFIGURED")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val conn = AcpConnection(
            transport = transport,
            scope = scope,
            onNotification = { _, _ -> },
            onServerRequest = { null },
        )
        return try {
            conn.start()
            val client = AcpSessionClient(conn, clientVersion, AcpClientCapabilities())
            val caps = client.initialize(timeoutMs = 10_000L)
            availableSnapshot(now, caps)
        } catch (_: Throwable) {
            unavailableSnapshot(now, RuntimeInstallState.INCOMPATIBLE_VERSION, "ACP_HANDSHAKE_FAILED")
        } finally {
            runCatching { conn.close() }
            scope.cancel()
        }
    }

    override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession {
        val transport = transportFactory() ?: error("ACP_RUNTIME_UNAVAILABLE")
        return LiveAcpSession(
            transport = transport,
            plan = plan,
            resumeRef = resume,
            clientVersion = clientVersion,
        )
    }

    private fun unavailableSnapshot(
        now: Long,
        state: RuntimeInstallState,
        digest: String,
    ): CapabilitySnapshot {
        val unsupported = CapabilityEvidence(
            supported = false,
            source = EvidenceSource.STATIC_DECLARATION,
            observedAtMillis = now,
            status = CapabilityStatus.UNSUPPORTED,
        )
        return CapabilitySnapshot(
            engineId = engineId,
            runtimeId = runtimeId,
            runtimeState = state,
            cliVersion = null,
            protocolDigest = digest,
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "acp:unavailable",
            textInput = unsupported,
            streaming = unsupported,
            functionTools = unsupported,
            webSearch = unsupported,
            structuredOutput = unsupported,
            attachments = unsupported,
            interrupt = unsupported,
            resume = unsupported,
            workspaceRead = unsupported,
            patchProposal = unsupported,
            commandExecution = unsupported,
            approvals = unsupported,
            usageReporting = unsupported,
            verifiedInstallation = false,
        )
    }

    private fun availableSnapshot(now: Long, caps: AcpAgentCapabilities): CapabilitySnapshot {
        fun cap(ok: Boolean) = CapabilityEvidence(
            supported = ok,
            source = EvidenceSource.LOCAL_RUNTIME_HANDSHAKE,
            observedAtMillis = now,
            status = if (ok) CapabilityStatus.AVAILABLE else CapabilityStatus.UNSUPPORTED,
        )
        return CapabilitySnapshot(
            engineId = engineId,
            runtimeId = runtimeId,
            runtimeState = RuntimeInstallState.READY,
            cliVersion = caps.agentVersion,
            protocolDigest = "acp_v${caps.protocolVersion}",
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "acp:v${caps.protocolVersion}:${caps.agentVersion ?: "unknown"}",
            textInput = cap(true),
            streaming = cap(true),
            functionTools = cap(false),
            webSearch = cap(false),
            structuredOutput = cap(false),
            attachments = cap(caps.promptImage),
            interrupt = cap(true),
            resume = cap(caps.loadSession),
            workspaceRead = cap(false),
            patchProposal = cap(false),
            commandExecution = cap(false),
            approvals = cap(true),
            usageReporting = cap(false),
            verifiedInstallation = true,
        )
    }
}

internal class LiveAcpSession(
    private val transport: AcpStdioTransport,
    private val plan: TurnPlan,
    private val resumeRef: ResumeRef?,
    private val clientVersion: String,
    private val hostEpoch: Long = 1L,
) : EngineSession {
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val inFlightPrompt = AtomicBoolean(false)
    private val terminalEmitted = AtomicBoolean(false)

    @Volatile
    private var activeSessionId: String? = resumeRef?.threadId
    @Volatile
    private var activeRunId: RunId? = null
    @Volatile
    private var activeSink: EngineEventSink? = null
    @Volatile
    private var connection: AcpConnection? = null
    @Volatile
    private var client: AcpSessionClient? = null
    @Volatile
    private var latestConfigOptions: List<AcpConfigOption> = emptyList()

    private data class PendingPermissionEntry(
        val request: AcpPermissionRequest,
        val deferred: CompletableDeferred<JSONObject>,
    )

    private val pendingPermissions = ConcurrentHashMap<String, PendingPermissionEntry>()

    fun currentConfigOptions(): List<AcpConfigOption> = latestConfigOptions

    override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
        check(inFlightPrompt.compareAndSet(false, true)) { "ACP_CONCURRENT_PROMPT_NOT_ALLOWED" }
        activeRunId = run.runId
        activeSink = sink

        val conn = AcpConnection(
            transport = transport,
            scope = sessionScope,
            onNotification = { method, params -> handleNotification(method, params) },
            onServerRequest = { req -> handleServerRequest(req) },
            onDisconnected = { reason ->
                failPendingPermissions()
                if (terminalEmitted.compareAndSet(false, true)) {
                    // Connection dropped before stopReason settled -> UNCERTAIN.
                    runCatching {
                        kotlinx.coroutines.runBlocking {
                            sink.onEvent(
                                EngineEvent.Terminal(
                                    runId = run.runId,
                                    status = EngineTerminalStatus.UNCERTAIN,
                                    errorCode = "ACP_DISCONNECTED:$reason",
                                    safeMessage = "ACP 连接已断开，结果待核对",
                                ),
                            )
                        }
                    }
                }
            },
        )
        connection = conn
        conn.start()

        val acpClient = AcpSessionClient(conn, clientVersion, AcpClientCapabilities())
        client = acpClient

        try {
            val caps = acpClient.initialize()
            val cwd = plan.workspaceBindings.firstOrNull()?.hostPath ?: "/"
            val existingId = activeSessionId?.takeIf { it.isNotBlank() }
            val sessionInfo = if (existingId != null) {
                // F16 / B10-05: NEVER silently call createSession (`session/new`) when resuming a
                // bound conversation on an ACP peer that lacks `loadSession`!
                if (!caps.loadSession) {
                    throw IllegalStateException("ACP_RESUME_UNSUPPORTED")
                }
                acpClient.loadSession(existingId, cwd)
            } else {
                acpClient.createSession(cwd)
            }
            activeSessionId = sessionInfo.sessionId
            latestConfigOptions = sessionInfo.configOptions

            // Apply requested model / thought_level via dynamic config options when advertised.
            applyRequestedConfigOptions(acpClient, sessionInfo.sessionId)

            sink.onEvent(
                EngineEvent.Started(
                    runId = run.runId,
                    threadId = sessionInfo.sessionId,
                    remoteTurnId = run.runId.value,
                    hostEpoch = hostEpoch,
                    confirmedModelId = plan.modelId.takeIf { it.isNotBlank() },
                    confirmedProviderId = caps.agentName ?: "acp",
                ),
            )

            val promptResult = acpClient.prompt(sessionInfo.sessionId, run.promptText)
            val normalizedStop = promptResult.stopReason.lowercase()
            val status = when (normalizedStop) {
                "end_turn", "max_tokens", "max_turn_requests" -> EngineTerminalStatus.COMPLETED
                "cancelled", "canceled" -> EngineTerminalStatus.INTERRUPTED
                "refusal" -> EngineTerminalStatus.FAILED
                else -> EngineTerminalStatus.UNCERTAIN
            }
            // §10.3 / X03: Keep max_tokens / max_turn_requests distinct from clean end_turn so UI
            // informs the user the reply was truncated and requires manual continuation.
            val errorCode = when (normalizedStop) {
                "max_tokens" -> "ACP_MAX_TOKENS"
                "max_turn_requests" -> "ACP_MAX_TURN_REQUESTS"
                "refusal" -> "ACP_REFUSAL"
                else -> null
            }
            val safeMsg = when (normalizedStop) {
                "max_tokens" -> "回答未完成（达到输出上限），如需继续请手动发送"
                "max_turn_requests" -> "回答未完成（达到本轮请求上限），如需继续请手动发送"
                "refusal" -> "ACP 代理拒绝了本次请求"
                else -> null
            }
            if (terminalEmitted.compareAndSet(false, true)) {
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = status,
                        errorCode = errorCode,
                        safeMessage = safeMsg,
                    ),
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: AcpDisconnectedException) {
            if (terminalEmitted.compareAndSet(false, true)) {
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = EngineTerminalStatus.UNCERTAIN,
                        errorCode = "ACP_DISCONNECTED",
                        safeMessage = "ACP 连接中断，结果待核对",
                    ),
                )
            }
        } catch (e: Throwable) {
            if (terminalEmitted.compareAndSet(false, true)) {
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = EngineTerminalStatus.FAILED,
                        errorCode = e.message?.take(64) ?: "ACP_ERROR",
                        safeMessage = "ACP 执行失败",
                    ),
                )
            }
        } finally {
            failPendingPermissions()
            inFlightPrompt.set(false)
        }
    }

    private suspend fun applyRequestedConfigOptions(acpClient: AcpSessionClient, sessionId: String) {
        val modelOpt = latestConfigOptions.firstOrNull { it.category == "model" || it.id == "model" }
        if (modelOpt != null && plan.modelId.isNotBlank() &&
            modelOpt.options.any { it.value == plan.modelId } &&
            modelOpt.currentValue != plan.modelId
        ) {
            latestConfigOptions = acpClient.setConfigOption(sessionId, modelOpt.id, plan.modelId)
        }
        val effortOpt = latestConfigOptions.firstOrNull { it.category == "thought_level" || it.id == "thought_level" }
        val requestedEffort = plan.effortId
        if (effortOpt != null && !requestedEffort.isNullOrBlank() &&
            effortOpt.options.any { it.value == requestedEffort } &&
            effortOpt.currentValue != requestedEffort
        ) {
            latestConfigOptions = acpClient.setConfigOption(sessionId, effortOpt.id, requestedEffort)
        }
    }

    private suspend fun handleNotification(method: String, params: JSONObject) {
        if (method != "session/update") return
        val runId = activeRunId ?: return
        val sink = activeSink ?: return
        val sessionId = params.optString("sessionId")
        if (sessionId.isNotBlank() && activeSessionId != null && sessionId != activeSessionId) return
        val update = params.optJSONObject("update") ?: return
        when (update.optString("sessionUpdate").trim()) {
            "agent_message_chunk" -> {
                val content = update.optJSONObject("content")
                val text = content?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    sink.onEvent(EngineEvent.TextDelta(runId = runId, itemId = "acp_msg_${runId.value}", delta = text))
                }
            }
            "agent_thought_chunk" -> {
                val content = update.optJSONObject("content")
                val text = content?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    sink.onEvent(EngineEvent.ReasoningDelta(runId = runId, itemId = "acp_thought_${runId.value}", delta = text, isSummary = true))
                }
            }
            "tool_call" -> {
                val callId = update.optString("toolCallId").ifBlank { "acp_tool" }
                val title = update.optString("title").ifBlank { update.optString("kind").ifBlank { "ACP Tool" } }
                val status = normalizeAcpToolStatus(update.optString("status"))
                sink.onEvent(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = callId,
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = status,
                        safeSummary = title,
                        toolName = update.optString("kind").takeIf { it.isNotBlank() } ?: title,
                    ),
                )
            }
            "tool_call_update" -> {
                val callId = update.optString("toolCallId").ifBlank { "acp_tool" }
                val title = update.optString("title").ifBlank { "ACP Tool" }
                val status = normalizeAcpToolStatus(update.optString("status"))
                sink.onEvent(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = callId,
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = status,
                        safeSummary = title,
                        toolName = title,
                    ),
                )
            }
            "config_options_update" -> {
                latestConfigOptions = AcpSessionClient.parseConfigOptions(update.optJSONArray("configOptions"))
            }
        }
    }

    private suspend fun handleServerRequest(req: com.kiyori.platform.engines.acp.AcpIncomingRequest): JSONObject? {
        // Default client policy: strictly reject unauthorized phone fs/* or terminal/* calls.
        if (req.method != "session/request_permission") return null
        val runId = activeRunId ?: return AcpSessionClient.buildPermissionCancelledOutcome()
        val sink = activeSink ?: return AcpSessionClient.buildPermissionCancelledOutcome()
        val parsed = AcpSessionClient.parsePermissionRequest(req)
        if (parsed.sessionId.isNotBlank() && activeSessionId != null && parsed.sessionId != activeSessionId) {
            return AcpSessionClient.buildPermissionCancelledOutcome()
        }
        val rpcKey = parsed.rpcId.canonicalKey
        val deferred = CompletableDeferred<JSONObject>()
        pendingPermissions[rpcKey] = PendingPermissionEntry(parsed, deferred)

        val digest = sha256Hex("acp|${parsed.sessionId}|$rpcKey|${parsed.title}")
        // S15 / P07: Only advertise "accept" when an explicit `allow_once` option exists;
        // NEVER map `allow_always` into one-time approval!
        val hasAllowOnce = parsed.options.any { it.kind == "allow_once" }
        val decisions = if (hasAllowOnce) listOf("accept", "decline") else listOf("decline")
        sink.onEvent(
            EngineEvent.ApprovalRequested(
                runId = runId,
                request = PendingRequestRef(
                    hostEpoch = hostEpoch,
                    threadId = parsed.sessionId.ifBlank { activeSessionId.orEmpty() },
                    turnId = runId.value,
                    rpcId = rpcKey,
                    itemId = parsed.toolCallId,
                    requestDigest = digest,
                    policyRevision = plan.policyRevision,
                    requestKind = "acp/permission",
                    summary = parsed.title.take(256),
                    availableDecisions = decisions,
                ),
            ),
        )
        return try {
            deferred.await()
        } finally {
            pendingPermissions.remove(rpcKey)
            runCatching {
                sink.onEvent(EngineEvent.ApprovalCleared(runId = runId, hostEpoch = hostEpoch, rpcId = rpcKey))
            }
        }
    }

    override suspend fun interrupt(run: RunId): InterruptReceipt {
        if (terminalEmitted.get()) return InterruptReceipt(run, InterruptAckState.ALREADY_TERMINAL)
        val sid = activeSessionId ?: return InterruptReceipt(run, InterruptAckState.NOT_FOUND)
        return try {
            client?.cancel(sid)
            failPendingPermissions()
            InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
        } catch (e: Throwable) {
            InterruptReceipt(run, InterruptAckState.FAILED, e.message)
        }
    }

    override suspend fun decideConfirmed(request: PendingRequestRef, decision: UserDecision): DecideOutcome {
        val entry = pendingPermissions[request.rpcId] ?: return DecideOutcome.NOT_FOUND
        if (request.hostEpoch != hostEpoch) return DecideOutcome.STALE_EPOCH
        if (entry.request.sessionId.isNotBlank() && activeSessionId != null && entry.request.sessionId != activeSessionId) {
            return DecideOutcome.STALE_EPOCH
        }
        val payload = when (decision) {
            UserDecision.DECLINE, UserDecision.CANCEL -> AcpSessionClient.buildPermissionCancelledOutcome()
            UserDecision.ACCEPT -> {
                // S15 / P07: Strictly match `allow_once` ONLY; never fall back to `allow_always` or any `allow*` prefix!
                val chosenOptionId = entry.request.options.firstOrNull { it.kind == "allow_once" }?.optionId
                if (chosenOptionId != null) {
                    AcpSessionClient.buildPermissionSelectedOutcome(chosenOptionId)
                } else {
                    AcpSessionClient.buildPermissionCancelledOutcome()
                }
            }
        }
        return if (entry.deferred.complete(payload)) DecideOutcome.CONFIRMED else DecideOutcome.NOT_FOUND
    }

    override suspend fun decide(request: PendingRequestRef, decision: UserDecision) {
        decideConfirmed(request, decision)
    }

    override suspend fun reconcile(run: RunId): ReconcileResult =
        ReconcileResult(run, ReconcileStatus.UNCERTAIN_MANUAL_CHECK, terminalCode = "ACP_NO_REMOTE_RECONCILE")

    override suspend fun close(reason: CloseReason) {
        if (!closed.compareAndSet(false, true)) return
        failPendingPermissions()
        runCatching { connection?.close() }
        sessionScope.cancel()
    }

    private fun failPendingPermissions() {
        val keys = pendingPermissions.keys.toList()
        for (k in keys) {
            pendingPermissions.remove(k)?.deferred?.complete(AcpSessionClient.buildPermissionCancelledOutcome())
        }
    }

    private fun normalizeAcpToolStatus(raw: String): String = when (raw.trim().lowercase()) {
        "completed", "done", "ok" -> "COMPLETED"
        "failed", "error" -> "FAILED"
        else -> "IN_PROGRESS"
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
