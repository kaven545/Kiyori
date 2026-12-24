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
import com.kiyori.capability.engines.SessionIdentity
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
            runtimeId = runtimeId,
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
            attachments = cap(false),
            interrupt = cap(true),
            resume = cap(caps.loadSession || caps.resumeSession),
            workspaceRead = cap(false),
            patchProposal = cap(false),
            commandExecution = cap(false),
            approvals = cap(true),
            usageReporting = cap(false),
            verifiedInstallation = true,
        )
    }
}

internal enum class AcpSessionPhase {
    OPENING,
    INITIALIZING,
    LOAD_REPLAY,
    CONFIGURING,
    PROMPT_ACTIVE,
    CANCELLING,
    SETTLED,
    CLOSED,
}

/** The wire may stay warm, never the per-run sink, permissions or MCP execution lease. */
internal class AcpWire(
    transport: AcpStdioTransport,
    clientVersion: String,
    val host: AcpHostTools? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile var owner: LiveAcpSession? = null
    @Volatile var connected = true
    var session: com.kiyori.platform.engines.acp.AcpSessionInfo? = null
    val connection = AcpConnection(
        transport, scope,
        onNotification = { method, params -> owner?.handleNotification(method, params) },
        onServerRequest = { request ->
            val current = owner
            if (current != null) current.handleServerRequest(request)
            else if (request.method == "session/request_permission") AcpSessionClient.buildPermissionCancelledOutcome()
            else null
        },
        onDisconnected = { connected = false },
    )
    val client = AcpSessionClient(connection, clientVersion, AcpClientCapabilities())

    fun disconnectIfStillCancelling(session: LiveAcpSession, graceMillis: Long) {
        scope.launch {
            delay(graceMillis)
            if (owner === session && session.awaitingCancel()) connection.close()
        }
    }

    fun dispose() {
        connected = false
        owner = null
        host?.revoke()
        runCatching { host?.stop() }
        connection.close()
        scope.cancel()
    }
}

internal class LiveAcpSession(
    private val transport: AcpStdioTransport,
    private val plan: TurnPlan,
    private val resumeRef: ResumeRef?,
    private val clientVersion: String,
    private val runtimeId: RuntimeId = RuntimeId("acp_stdio"),
    private val hostEpoch: Long = 1L,
    private val sessionInstanceId: String = "acp_${UUID.randomUUID().toString().replace("-", "").take(16)}",
    private val workspaceCwdOverride: String? = null,
    private val importImage: ((String, String) -> String?)? = null,
    private val allowInteractivePermissions: Boolean = true,
    private val strictModelVerification: Boolean = true,
    private val wire: AcpWire = AcpWire(transport, clientVersion),
    private val cancelGraceMillis: Long = 8_000L,
    private val onIdle: (suspend (String) -> Unit)? = null,
    private val onCloseTransport: (suspend (CloseReason) -> Unit)? = null,
) : EngineSession {
    override val sessionIdentity: SessionIdentity = SessionIdentity(
        sessionInstanceId = sessionInstanceId,
        hostEpoch = hostEpoch,
        runtimeId = runtimeId,
        policyRevision = plan.policyRevision,
    )

    private var reusable = false
    private val closed = AtomicBoolean(false)
    private val inFlightPrompt = AtomicBoolean(false)
    private val terminalEmitted = AtomicBoolean(false)
    private val cancelSent = AtomicBoolean(false)
    private val phase = AtomicReference(AcpSessionPhase.OPENING)
    private val replayedUpdateCount = AtomicInteger(0)

    @Volatile
    private var activeSessionId: String? = resumeRef?.threadId
    @Volatile
    private var activeRunId: RunId? = null
    @Volatile
    private var activeSink: EngineEventSink? = null
    @Volatile
    private var client: AcpSessionClient? = null
    @Volatile
    private var latestConfigOptions: List<AcpConfigOption> = emptyList()
    @Volatile
    private var promptDispatched: Boolean = false

    private data class PendingPermissionEntry(
        val request: AcpPermissionRequest,
        val deferred: CompletableDeferred<JSONObject>,
    )

    private data class ConfirmedConfig(
        val modelId: String?,
        val effortId: String?,
    )

    private val usage = AcpUsage()
    private val tools = AcpTools()
    private val imageLinks = AcpImageLinks()
    private var segment = 0
    private var lastBlock = ""
    private fun segmentId(run: RunId, type: String): String {
        if (lastBlock != type) {
            lastBlock = type
            segment++
        }
        return "acp_${type}_${run.value}_$segment"
    }

    private fun isAuthorizedWorkspacePath(rawPath: String): Boolean {
        val normalized = rawPath.trim().replace('\\', '/')
        if (!normalized.startsWith("/") || normalized.split('/').any { it == ".." }) return false
        val roots = buildList {
            plan.workspaceBindings.forEach {
                if (it.hostPath.startsWith("/")) add(it.hostPath.trimEnd('/'))
                if (it.displayPath.startsWith("/")) add(it.displayPath.trimEnd('/'))
            }
            plan.workspaceRoots.forEach { if (it.startsWith("/")) add(it.trimEnd('/')) }
        }.distinct()
        return roots.any { root ->
            root.isNotEmpty() && (normalized == root || normalized.startsWith("$root/"))
        }
    }

    private suspend fun publishText(run: RunId, sink: EngineEventSink, text: String, end: Boolean = false) {
        suspend fun emit(part: String) {
            if (part.isNotEmpty()) sink.onEvent(EngineEvent.TextDelta(run, segmentId(run, "msg"), part))
        }
        if (importImage == null) return emit(text)
        imageLinks.append(text, end, ::emit, preserveLink = ::isAuthorizedWorkspacePath) { path ->
            if (!publishFile(run, sink, path)) emit("〔图片引用无法读取〕")
        }
    }

    private suspend fun publishFile(run: RunId, sink: EngineEventSink, path: String): Boolean {
        val session = activeSessionId ?: return false
        val local = importImage?.invoke(session, path) ?: return false
        publishImage(run, sink, path = local)
        imageLinks.imported(path, local)
        return true
    }

    private suspend fun publishImage(run: RunId, sink: EngineEventSink, data: String? = null, path: String? = null) {
        sink.onEvent(EngineEvent.ItemUpsert(
            runId = run, itemId = segmentId(run, "image_${segment + 1}"),
            kind = EngineItemKind.IMAGE_GENERATION, state = "COMPLETED",
            safeSummary = "Antigravity 图片", toolName = "generate_image", imageBase64 = data, imagePath = path,
        ))
    }

    private val pendingPermissions = ConcurrentHashMap<String, PendingPermissionEntry>()

    fun currentConfigOptions(): List<AcpConfigOption> = latestConfigOptions

    fun observedReplayUpdateCount(): Int = replayedUpdateCount.get()

    override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
        check(inFlightPrompt.compareAndSet(false, true)) { "ACP_CONCURRENT_PROMPT_NOT_ALLOWED" }
        activeRunId = run.runId
        activeSink = sink
        phase.set(AcpSessionPhase.INITIALIZING)

        wire.owner = this
        wire.connection.start()
        val acpClient = wire.client
        client = acpClient
        try {
            val caps = acpClient.negotiatedCapabilities ?: acpClient.initialize()
            check(wire.host == null || caps.httpMcp) { "ACP_HTTP_MCP_UNSUPPORTED" }
            val servers = if (wire.session == null) wire.host?.configuration() ?: org.json.JSONArray()
                else org.json.JSONArray()
            val cwd = workspaceCwdOverride?.takeIf { it.isNotBlank() }
                ?: plan.workspaceBindings.firstOrNull()?.hostPath
                ?: "/"
            val existingId = activeSessionId?.takeIf { it.isNotBlank() }
            val sessionInfo = wire.session?.also {
                check(it.sessionId == existingId) { "ACP_SESSION_ID_MISMATCH" }
            } ?: if (existingId != null) {
                // F16 / B10-05: NEVER silently call createSession (`session/new`) when resuming a
                // bound conversation on an ACP peer that lacks both `loadSession` and `resumeSession`!
                when {
                    caps.resumeSession -> {
                        phase.set(AcpSessionPhase.CONFIGURING)
                        acpClient.resumeSession(existingId, cwd, servers, timeoutMs = 55_000L)
                    }
                    caps.loadSession -> {
                        // Strict LOAD_REPLAY isolation: historical session/update notifications emitted
                        // during session/load MUST NOT leak into the current turn's text/tools/approvals!
                        phase.set(AcpSessionPhase.LOAD_REPLAY)
                        acpClient.loadSession(existingId, cwd, servers, timeoutMs = 55_000L)
                    }
                    else -> throw IllegalStateException("ACP_RESUME_UNSUPPORTED")
                }
            } else {
                phase.set(AcpSessionPhase.CONFIGURING)
                acpClient.createSession(cwd, servers, timeoutMs = 55_000L)
            }
            activeSessionId = sessionInfo.sessionId
            latestConfigOptions = sessionInfo.configOptions

            // Strictly validate & confirm requested model / thought_level BEFORE dispatching prompt!
            phase.set(AcpSessionPhase.CONFIGURING)
            val confirmed = applyAndVerifyConfigOptions(acpClient, sessionInfo.sessionId)

            // Transition to PROMPT_ACTIVE immediately before writing session/prompt so only current-turn
            // notifications enter the sink.
            check(!cancelSent.get()) { "ACP_CANCELLED" }
            phase.set(AcpSessionPhase.PROMPT_ACTIVE)

            // Never fabricate remoteTurnId from local runId; pass empty string so RunJournal uses
            // session-correlated tracking while keeping Codex's strict remoteTurnId invariant intact.
            sink.onEvent(
                EngineEvent.Started(
                    runId = run.runId,
                    threadId = sessionInfo.sessionId,
                    remoteTurnId = "",
                    hostEpoch = hostEpoch,
                    confirmedModelId = confirmed.modelId,
                    confirmedEffortId = confirmed.effortId,
                    confirmedProviderId = caps.agentName ?: "acp",
                ),
            )

            check(!cancelSent.get()) { "ACP_CANCELLED" }
            // Recheck image support on the actual connection before admitting host tools.
            wire.host?.admit(if (caps.promptImage) run else run.copy(plan = plan.copy(modelSupportsVision = false)))
            val promptResult = try {
                check(!cancelSent.get()) { "ACP_CANCELLED" }
                promptDispatched = true
                acpClient.prompt(sessionInfo.sessionId, run.promptText)
            } finally {
                wire.host?.revoke()
            }
            publishText(run.runId, sink, "", end = true)
            usage.observe(final = promptResult.usage)?.let { sink.onEvent(EngineEvent.UsageObserved(run.runId, it)) }
            val normalizedStop = promptResult.stopReason.lowercase()
            if (normalizedStop == "end_turn" && !cancelSent.get() && pendingPermissions.isEmpty()) {
                wire.session = sessionInfo.copy(configOptions = latestConfigOptions)
                reusable = true
            }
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
            phase.set(AcpSessionPhase.SETTLED)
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
            phase.set(AcpSessionPhase.SETTLED)
            throw cancel
        } catch (e: AcpDisconnectedException) {
            phase.set(AcpSessionPhase.SETTLED)
            val status = when {
                promptDispatched -> EngineTerminalStatus.UNCERTAIN
                cancelSent.get() -> EngineTerminalStatus.INTERRUPTED
                else -> EngineTerminalStatus.FAILED
            }
            val safeMsg = when (status) {
                EngineTerminalStatus.INTERRUPTED -> null
                EngineTerminalStatus.UNCERTAIN -> "ACP 连接中断，结果待核对"
                else -> "ACP 连接在发送前中断，原稿已保留"
            }
            if (terminalEmitted.compareAndSet(false, true)) {
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = status,
                        errorCode = when {
                            status == EngineTerminalStatus.INTERRUPTED -> null
                            cancelSent.get() -> "ACP_CANCEL_UNVERIFIED"
                            e.reason == "FRAME_TOO_LARGE" -> "ACP_FRAME_TOO_LARGE"
                            e.reason == "RPC_TIMEOUT" -> "ACP_RPC_TIMEOUT"
                            e.reason == "EOF" -> "ACP_STREAM_EOF"
                            else -> "ACP_DISCONNECTED"
                        },
                        safeMessage = safeMsg,
                    ),
                )
            }
        } catch (e: Throwable) {
            phase.set(AcpSessionPhase.SETTLED)
            // An RPC error may contain raw tool output. Persist only locally defined codes.
            val code = when {
                cancelSent.get() && !promptDispatched -> "ACP_CANCELLED"
                e is com.kiyori.platform.engines.acp.AcpRpcErrorException -> "ACP_RPC_ERROR"
                e is IllegalStateException && e.message?.matches(Regex("ACP_[A-Z_]{1,60}")) == true -> e.message!!
                else -> "ACP_ERROR"
            }
            val safeMsg = when (code) {
                "ACP_CANCELLED" -> null
                "ACP_HTTP_MCP_UNSUPPORTED" -> "当前组件不支持工具连接，请更新组件或关闭 Antigravity 工具连接"
                "ACP_AUTO_UNAVAILABLE" -> "当前运行时未提供自动模式，请切换到请求人工审查"
                "ACP_MODE_MISMATCH" -> "运行时未确认权限模式，未发送消息"
                "ACP_MODEL_UNAVAILABLE" -> "所选模型在当前账号目录中不可用，未发送消息"
                "ACP_MODEL_MISMATCH" -> "运行时未能确认所选模型，已在发送前中止"
                "ACP_EFFORT_UNAVAILABLE", "ACP_EFFORT_MISMATCH" -> "所选思考强度在当前模型上不可用，未发送消息"
                "ACP_RESUME_UNSUPPORTED" -> "原会话不支持恢复，请保留记录并新建分支"
                else -> "ACP 执行失败"
            }
            if (terminalEmitted.compareAndSet(false, true)) {
                sink.onEvent(
                    EngineEvent.Terminal(
                        runId = run.runId,
                        status = if (code == "ACP_CANCELLED") EngineTerminalStatus.INTERRUPTED else EngineTerminalStatus.FAILED,
                        errorCode = code.takeUnless { it == "ACP_CANCELLED" },
                        safeMessage = safeMsg,
                    ),
                )
            }
        } finally {
            failPendingPermissions()
            inFlightPrompt.set(false)
        }
    }

    private suspend fun applyAndVerifyConfigOptions(
        acpClient: AcpSessionClient,
        sessionId: String,
    ): ConfirmedConfig {
        if (runtimeId == RuntimeId.ACP_ANTIGRAVITY) {
            val automatic = plan.permissionPreset == com.kiyori.capability.engines.CodexPermissionPreset.AUTO_REVIEW
            val mode = latestConfigOptions.firstOrNull { it.id == "mode" }
            val target = if (automatic) "auto" else "default"
            if (automatic && mode?.options?.none { it.value == target } != false) error("ACP_AUTO_UNAVAILABLE")
            if (mode != null && mode.currentValue != target) {
                latestConfigOptions = acpClient.setConfigOption(sessionId, mode.id, target)
                check(latestConfigOptions.singleOrNull { it.id == mode.id }?.currentValue == target) {
                    "ACP_MODE_MISMATCH"
                }
            }
        }
        val requestedModel = plan.modelId.trim()
        var modelOpt = latestConfigOptions.firstOrNull { it.category == "model" || it.id == "model" }
        var confirmedModel: String? = modelOpt?.currentValue

        if (requestedModel.isNotEmpty()) {
            if (modelOpt == null) {
                if (strictModelVerification) throw IllegalStateException("ACP_MODEL_UNAVAILABLE")
            } else {
                val listedValues = modelOpt.options.map { it.value }.toSet()
                val matchesAdvertised = requestedModel in listedValues ||
                    (listedValues.isEmpty() && modelOpt.currentValue == requestedModel)
                if (!matchesAdvertised) {
                    throw IllegalStateException("ACP_MODEL_UNAVAILABLE")
                }
                if (modelOpt.currentValue != requestedModel) {
                    val updated = acpClient.setConfigOption(sessionId, modelOpt.id, requestedModel)
                    if (updated.isNotEmpty()) {
                        latestConfigOptions = updated
                    }
                    modelOpt = latestConfigOptions.firstOrNull { it.category == "model" || it.id == "model" }
                    // If server returned updated configOptions, strictly verify currentValue matches requestedModel!
                    if (updated.isNotEmpty()) {
                        val actual = modelOpt?.currentValue
                        if (actual != null && actual != requestedModel) {
                            throw IllegalStateException("ACP_MODEL_MISMATCH")
                        }
                        confirmedModel = actual ?: requestedModel
                    } else {
                        // Server acknowledged set_config_option with empty options array (legacy/minimal peer)
                        confirmedModel = requestedModel
                    }
                } else {
                    confirmedModel = modelOpt.currentValue
                }
            }
        }

        val requestedEffort = plan.effortId?.trim()?.takeIf { it.isNotEmpty() }
        var effortOpt = latestConfigOptions.firstOrNull { it.category == "thought_level" || it.id == "thought_level" }
        var confirmedEffort: String? = effortOpt?.currentValue

        if (requestedEffort != null) {
            if (effortOpt == null) {
                if (strictModelVerification) throw IllegalStateException("ACP_EFFORT_UNAVAILABLE")
            } else {
                val allowedEfforts = effortOpt.options.map { it.value }.toSet()
                if (allowedEfforts.isNotEmpty() && requestedEffort !in allowedEfforts) {
                    throw IllegalStateException("ACP_EFFORT_UNAVAILABLE")
                }
                if (effortOpt.currentValue != requestedEffort) {
                    val updated = acpClient.setConfigOption(sessionId, effortOpt.id, requestedEffort)
                    if (updated.isNotEmpty()) {
                        latestConfigOptions = updated
                    }
                    effortOpt = latestConfigOptions.firstOrNull { it.category == "thought_level" || it.id == "thought_level" }
                    if (updated.isNotEmpty()) {
                        val actual = effortOpt?.currentValue
                        if (actual != null && actual != requestedEffort) {
                            throw IllegalStateException("ACP_EFFORT_MISMATCH")
                        }
                        confirmedEffort = actual ?: requestedEffort
                    } else {
                        confirmedEffort = requestedEffort
                    }
                } else {
                    confirmedEffort = effortOpt.currentValue
                }
            }
        }

        // Empty acknowledgements cannot establish which model received a billable prompt.
        if (runtimeId == RuntimeId.ACP_ANTIGRAVITY) {
            val automatic = plan.permissionPreset == com.kiyori.capability.engines.CodexPermissionPreset.AUTO_REVIEW
            val finalMode = latestConfigOptions.singleOrNull { it.id == "mode" }
            if (automatic || finalMode != null) {
                check(finalMode?.currentValue == (if (automatic) "auto" else "default")) { "ACP_MODE_MISMATCH" }
            }
            check(latestConfigOptions.singleOrNull { it.id == "model" }?.currentValue == requestedModel) {
                "ACP_MODEL_MISMATCH"
            }
            if (requestedEffort != null) {
                check(latestConfigOptions.singleOrNull { it.id == "thought_level" }?.currentValue == requestedEffort) {
                    "ACP_EFFORT_MISMATCH"
                }
            }
        }
        return ConfirmedConfig(modelId = confirmedModel, effortId = confirmedEffort)
    }

    internal suspend fun handleNotification(method: String, params: JSONObject) {
        if (method != "session/update") return
        val sessionId = params.optString("sessionId")
        if (sessionId.isNotBlank() && activeSessionId != null && sessionId != activeSessionId) return
        val update = params.optJSONObject("update") ?: return
        val updateType = update.optString("sessionUpdate").trim()

        if (updateType == "config_options_update") {
            val parsed = AcpSessionClient.parseConfigOptions(update.optJSONArray("configOptions"))
            if (parsed.isNotEmpty()) {
                latestConfigOptions = parsed
            }
            return
        }

        val currentPhase = phase.get()
        // Strict phase isolation: ignore all historical replay updates during LOAD_REPLAY
        // and any updates before PROMPT_ACTIVE or after SETTLED/CLOSED!
        if (currentPhase == AcpSessionPhase.LOAD_REPLAY) {
            replayedUpdateCount.incrementAndGet()
            return
        }
        if (currentPhase != AcpSessionPhase.PROMPT_ACTIVE && currentPhase != AcpSessionPhase.CANCELLING) {
            return
        }

        val runId = activeRunId ?: return
        val sink = activeSink ?: return
        when (updateType) {
            "agent_message_chunk" -> {
                val content = update.optJSONObject("content")
                val text = content?.optString("text").orEmpty()
                if (text.isNotEmpty()) publishText(runId, sink, text)
                if (importImage != null && content?.optString("type") == "image") {
                    val data = (content.opt("data") as? String)?.takeIf { it.isNotBlank() } ?: return
                    publishText(runId, sink, "", end = true)
                    publishImage(runId, sink, data)
                }
            }
            "agent_thought_chunk" -> {
                val content = update.optJSONObject("content")
                val text = content?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    sink.onEvent(EngineEvent.ReasoningDelta(runId = runId, itemId = segmentId(runId, "thought"), delta = text, isSummary = false))
                }
            }
            "usage_update" -> usage.observe(update)?.let { sink.onEvent(EngineEvent.UsageObserved(runId, it)) }
            "plan" -> {
                val steps = extractPlanSteps(update.optJSONArray("entries") ?: update.optJSONArray("steps"))
                if (steps.isNotEmpty()) {
                    sink.onEvent(EngineEvent.PlanChanged(runId, steps))
                }
            }
            "tool_call", "tool_call_update" -> tools.observe(runId, update)?.let {
                publishText(runId, sink, "", end = true)
                lastBlock = "tool"
                sink.onEvent(it)
                if (it.toolName == "update_steps") {
                    val args = update.optJSONObject("rawInput") ?: update.optJSONObject("args")
                    val steps = extractPlanSteps(args?.optJSONArray("steps"))
                    if (steps.isNotEmpty()) {
                        sink.onEvent(EngineEvent.PlanChanged(runId, steps))
                    }
                }
                if (importImage != null && currentPhase == AcpSessionPhase.PROMPT_ACTIVE && sessionId.isNotBlank()) {
                    imageLinks.completedRead(it, update, sessionId, workspaceCwdOverride.orEmpty())?.let { path ->
                        publishFile(runId, sink, path)
                    }
                }
            }
        }
    }

    private fun extractPlanSteps(array: org.json.JSONArray?): List<com.kiyori.capability.engines.EnginePlanStep> {
        if (array == null || array.length() == 0) return emptyList()
        val out = ArrayList<com.kiyori.capability.engines.EnginePlanStep>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title").ifBlank { obj.optString("content") }.trim()
            if (title.isEmpty()) continue
            val id = obj.optString("id").trim().ifBlank { "step_${i + 1}" }
            val status = obj.optString("status").trim().lowercase().ifBlank { "pending" }
            out += com.kiyori.capability.engines.EnginePlanStep(id = id, title = title, status = status)
        }
        return out
    }

    internal suspend fun handleServerRequest(req: com.kiyori.platform.engines.acp.AcpIncomingRequest): JSONObject? {
        // Default client policy: strictly reject unauthorized phone fs/* or terminal/* calls.
        if (req.method != "session/request_permission") return null
        val currentPhase = phase.get()
        // Never allow permissions during replay, initialization, cancelling, or after settlement!
        if (currentPhase != AcpSessionPhase.PROMPT_ACTIVE) {
            return AcpSessionClient.buildPermissionCancelledOutcome()
        }
        val runId = activeRunId ?: return AcpSessionClient.buildPermissionCancelledOutcome()
        val sink = activeSink ?: return AcpSessionClient.buildPermissionCancelledOutcome()
        val parsed = AcpSessionClient.parsePermissionRequest(req)
        if (parsed.sessionId.isNotBlank() && activeSessionId != null && parsed.sessionId != activeSessionId) {
            return AcpSessionClient.buildPermissionCancelledOutcome()
        }
        // Under strict L1_TEXT_ONLY policy, deny all native tool permission requests automatically
        // (preferring explicit reject_once if offered, else cancelled) and emit a safe audit item.
        if (!allowInteractivePermissions) {
            val rejectOpt = parsed.options.firstOrNull { it.kind == "reject_once" }
            val safeTitle = parsed.title.take(128)
            runCatching {
                sink.onEvent(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = parsed.toolCallId ?: "acp_denied_${parsed.rpcId.canonicalKey}",
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = "FAILED",
                        safeSummary = "已按纯文本安全策略拒绝工具请求：$safeTitle",
                        toolName = "acp_policy_guard",
                    ),
                )
            }
            return if (rejectOpt != null) {
                AcpSessionClient.buildPermissionSelectedOutcome(rejectOpt.optionId)
            } else {
                AcpSessionClient.buildPermissionCancelledOutcome()
            }
        }

        if (runtimeId == RuntimeId.ACP_ANTIGRAVITY) {
            if (parsed.sessionId.isBlank() || parsed.toolCallId.isNullOrBlank()) {
                return AcpSessionClient.buildPermissionCancelledOutcome()
            }
            // Never persist a CLI permission or approve an ambiguous option, even in full access.
            if (plan.permissionPreset == com.kiyori.capability.engines.CodexPermissionPreset.FULL_ACCESS) {
                val once = parsed.options.singleOrNull { it.kind == "allow_once" }
                return once?.let { AcpSessionClient.buildPermissionSelectedOutcome(it.optionId) }
                    ?: AcpSessionClient.buildPermissionCancelledOutcome()
            }
        }
        val rpcKey = parsed.rpcId.canonicalKey
        val deferred = CompletableDeferred<JSONObject>()
        if (pendingPermissions.putIfAbsent(rpcKey, PendingPermissionEntry(parsed, deferred)) != null) {
            // Duplicate in-flight rpcId must never overwrite an existing pending approval!
            return AcpSessionClient.buildPermissionCancelledOutcome()
        }

        val args = req.params.optJSONObject("toolCall")?.optJSONObject("rawInput")
        val detail = listOf("command", "command_line", "CommandLine", "Path", "path", "file_path", "TargetFile", "url", "tool_name", "ToolName")
            .firstNotNullOfOrNull { args?.opt(it) as? String }
        val digest = sha256Hex("acp|${parsed.sessionId}|$rpcKey|${parsed.title}")
        // S15 / P07: Only advertise "accept" when an explicit, unique `allow_once` option exists;
        // NEVER map `allow_always` or blank `kind` into one-time approval!
        val allowOnceOptions = parsed.options.filter { it.kind == "allow_once" }
        val hasUniqueAllowOnce = allowOnceOptions.size == 1
        val decisions = if (hasUniqueAllowOnce) listOf("accept", "decline") else listOf("decline")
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
                    summary = tools.preview(parsed.title).take(512),
                    affectedPaths = listOfNotNull(detail?.takeUnless { it == parsed.title }?.let(tools::preview)),
                    availableDecisions = decisions,
                    sessionInstanceId = sessionInstanceId,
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

    internal fun awaitingCancel() = cancelSent.get() && !terminalEmitted.get() && !closed.get()

    override suspend fun interrupt(run: RunId): InterruptReceipt {
        if (terminalEmitted.get()) return InterruptReceipt(run, InterruptAckState.ALREADY_TERMINAL)
        if (run != activeRunId) return InterruptReceipt(run, InterruptAckState.NOT_FOUND)
        if (!cancelSent.compareAndSet(false, true)) return InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
        phase.set(AcpSessionPhase.CANCELLING)
        wire.host?.revoke()
        failPendingPermissions()
        // session/cancel is a notification. A silent peer must not hold the engine
        // slot until the long prompt timeout, nor imply the command was undone.
        wire.disconnectIfStillCancelling(this, cancelGraceMillis)
        return withContext(Dispatchers.IO) {
            try {
                val sid = activeSessionId
                if (sid != null && promptDispatched) client?.cancel(sid) else wire.connection.close()
                InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
            } catch (_: Exception) {
                wire.connection.close()
                InterruptReceipt(run, InterruptAckState.FAILED, "ACP_CANCEL_UNVERIFIED")
            }
        }
    }

    override suspend fun decideConfirmed(request: PendingRequestRef, decision: UserDecision): DecideOutcome {
        val entry = pendingPermissions[request.rpcId] ?: return DecideOutcome.NOT_FOUND
        if (phase.get() != AcpSessionPhase.PROMPT_ACTIVE || request.turnId != activeRunId?.value ||
            request.threadId != activeSessionId || request.itemId != entry.request.toolCallId ||
            request.policyRevision != plan.policyRevision ||
            request.requestDigest != sha256Hex("acp|${entry.request.sessionId}|${request.rpcId}|${entry.request.title}")
        ) return DecideOutcome.STALE_EPOCH
        if (request.hostEpoch != hostEpoch) return DecideOutcome.STALE_EPOCH
        if (request.sessionInstanceId.isNotEmpty() && request.sessionInstanceId != sessionInstanceId) {
            return DecideOutcome.STALE_EPOCH
        }
        if (entry.request.sessionId.isNotBlank() && activeSessionId != null && entry.request.sessionId != activeSessionId) {
            return DecideOutcome.STALE_EPOCH
        }
        val payload = when (decision) {
            UserDecision.DECLINE -> {
                val rejectOnce = entry.request.options.firstOrNull { it.kind == "reject_once" }?.optionId
                if (rejectOnce != null) AcpSessionClient.buildPermissionSelectedOutcome(rejectOnce)
                else AcpSessionClient.buildPermissionCancelledOutcome()
            }
            UserDecision.CANCEL -> AcpSessionClient.buildPermissionCancelledOutcome()
            UserDecision.ACCEPT -> {
                // S15 / P07: Strictly match unique `allow_once` ONLY; never fall back to `allow_always` or blank kind!
                val allowOnce = entry.request.options.filter { it.kind == "allow_once" }
                val chosenOptionId = allowOnce.singleOrNull()?.optionId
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
        phase.set(AcpSessionPhase.CLOSED)
        failPendingPermissions()
        wire.owner = null
        wire.host?.revoke()
        val sid = activeSessionId
        if (onIdle != null && reusable && wire.connected && sid != null && reason == CloseReason.IDLE_RECLAIM) {
            onIdle.invoke(sid)
            return
        }
        wire.dispose()
        runCatching { onCloseTransport?.invoke(reason) }
    }

    private fun failPendingPermissions() {
        val keys = pendingPermissions.keys.toList()
        for (k in keys) {
            pendingPermissions.remove(k)?.deferred?.complete(AcpSessionClient.buildPermissionCancelledOutcome())
        }
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
