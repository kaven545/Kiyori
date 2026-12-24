package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.CapabilityStatus
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineDescriptor
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.platform.engines.antigravity.LiveAntigravityChannel
import com.kiyori.runtime.engines.codex.CodexToolHandler
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

/**
 * Production Antigravity ACP v1 [EngineAdapter] backed by the isolated companion APK's
 * [com.kiyori.engine.ipc.IAntigravitySession] service.
 *
 * Security & correctness invariants:
 * - The companion owns native tools. No host fs or terminal callbacks are exposed.
 * - Requires verified same-signature companion session service, active Google registrationId + grantEpoch,
 *   and real negotiated model confirmation before writing `session/prompt`.
 * - Uses per-binding isolated companion empty workspace as `cwd` (never host storage paths).
 */
internal class AntigravityEngineAdapter(
    private val accountOwner: AntigravityAccountOwner,
    private val toolHandler: CodexToolHandler,
    private val saveImage: (String, java.io.InputStream, Long) -> String?,
    private val clientVersion: String = "0.1.0",
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : EngineAdapter {
    override val descriptor: EngineDescriptor = EngineDescriptor(
        id = EngineId.ANTIGRAVITY,
        runtimeId = RuntimeId.ACP_ANTIGRAVITY,
        builtIn = false,
        productionVisible = true,
        supportsUninstall = true,
        defaultMaxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
    )

    override suspend fun inspect(input: ProbeInput): CapabilitySnapshot {
        val now = clockMillis()
        val installed = accountOwner.connector.inspectInstallation()
        val overview = accountOwner.overview.value

        fun cap(ok: Boolean, source: EvidenceSource = EvidenceSource.LOCAL_RUNTIME_HANDSHAKE) =
            CapabilityEvidence(
                supported = ok,
                source = source,
                observedAtMillis = now,
                status = if (ok) CapabilityStatus.AVAILABLE else CapabilityStatus.UNSUPPORTED,
            )

        if (installed.issue != null) {
            val state = if (installed.issue.contains("安装")) {
                RuntimeInstallState.NOT_INSTALLED
            } else {
                RuntimeInstallState.FAULTED
            }
            return unavailable(now, state, "ANTIGRAVITY_COMPONENT_UNAVAILABLE")
        }
        if (!installed.supportsSession) {
            return unavailable(now, RuntimeInstallState.INCOMPATIBLE_VERSION, "ANTIGRAVITY_SESSION_UNSUPPORTED")
        }
        if (!overview.connected || overview.registrationId.isNullOrBlank() || overview.grantEpoch <= 0L) {
            return unavailable(now, RuntimeInstallState.AUTH_REQUIRED, "ANTIGRAVITY_AUTH_REQUIRED")
        }
        val cat = overview.catalog
        val cliVersion = cat?.cliVersion ?: overview.cliVersion
        val supportsResume = cat != null && (cat.loadSessionSupported || cat.resumeSessionSupported)
        return CapabilitySnapshot(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            runtimeState = RuntimeInstallState.READY,
            cliVersion = cliVersion,
            protocolDigest = "acp_v1:antigravity",
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "antigravity:${cliVersion ?: "unknown"}:${overview.grantEpoch}",
            textInput = cap(true),
            streaming = cap(true),
            functionTools = cap(cat?.supportsHttpMcp == true, EvidenceSource.MODEL_CATALOG),
            webSearch = cap(true),
            structuredOutput = cap(false),
            attachments = cap(false),
            interrupt = cap(true),
            resume = cap(supportsResume, if (cat != null) EvidenceSource.MODEL_CATALOG else EvidenceSource.LOCAL_RUNTIME_HANDSHAKE),
            workspaceRead = cap(false),
            patchProposal = cap(false),
            commandExecution = cap(false),
            approvals = cap(true),
            usageReporting = cap(true),
            verifiedCombinationKey = "${overview.installationId ?: "local"}:${overview.grantEpoch}",
            verifiedInstallation = true,
        )
    }

    private class Idle(
        val plan: TurnPlan, val thread: String, val wire: AcpWire, val channel: LiveAntigravityChannel,
    ) {
        fun dispose() {
            wire.dispose()
            channel.close(false)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var idle: Idle? = null
    private var expiry: Job? = null

    init {
        // Catalog and account changes require exclusive access. Usage queries keep the wire warm.
        accountOwner.releaseIdle = {
            expiry?.cancel()
            idle?.dispose()
            idle = null
        }
    }

    override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession = accountOwner.runtimeLock.withLock {
        val funding = plan.funding as? FundingRef.HostAccount ?: error("FUNDING_COMBINATION_UNSUPPORTED")
        check(funding.runtime == RuntimeId.ACP_ANTIGRAVITY) { "FUNDING_COMBINATION_UNSUPPORTED" }
        expiry?.cancel()
        val previous = idle
        idle = null
        val warm = previous?.takeIf {
            it.wire.connected && it.thread == resume?.threadId && it.plan.bindingId == plan.bindingId &&
                it.plan.funding == plan.funding && it.plan.chatId == plan.chatId &&
                it.plan.allowedToolIds == plan.allowedToolIds && it.plan.permissionPreset == plan.permissionPreset &&
                it.plan.workspaceBindings == plan.workspaceBindings && it.plan.policyRevision == plan.policyRevision
        }
        if (warm == null) previous?.dispose()
        val channel = warm?.channel ?: accountOwner.connector.openTurnSession(
            bindingScopeKey = plan.bindingId.value,
            expectedRegistrationId = funding.registration.value,
            expectedGrantEpoch = funding.grantEpoch,
            policyRevision = plan.policyRevision,
        ).getOrThrow()
        val wire = warm?.wire ?: AcpWire(channel.transport, clientVersion,
            if (plan.allowedToolIds.isNullOrEmpty()) null else AcpHostTools(plan, toolHandler))
        LiveAcpSession(
            transport = channel.transport,
            plan = plan,
            resumeRef = resume,
            clientVersion = clientVersion,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            hostEpoch = channel.hostEpoch,
            sessionInstanceId = channel.channelId,
            workspaceCwdOverride = channel.workspaceCwd,
            importImage = { session, path ->
                channel.importImage(session, path) { input, length -> saveImage(plan.chatId, input, length) }
            },
            wire = wire,
            onIdle = { sid ->
                accountOwner.runtimeLock.withLock {
                    val parked = Idle(plan, sid, wire, channel)
                    idle = parked
                    expiry = scope.launch {
                        delay(180_000)
                        accountOwner.runtimeLock.withLock {
                            if (idle === parked) {
                                idle = null
                                parked.dispose()
                            }
                        }
                    }
                }
            },
            onCloseTransport = { reason ->
                channel.close(force = reason == CloseReason.USER_STOP || reason == CloseReason.HOST_DISCONNECTED)
            },
        )
    }

    private fun unavailable(
        now: Long,
        state: RuntimeInstallState,
        digest: String,
    ): CapabilitySnapshot {
        val no = CapabilityEvidence(
            supported = false,
            source = EvidenceSource.STATIC_DECLARATION,
            observedAtMillis = now,
            status = CapabilityStatus.UNSUPPORTED,
        )
        return CapabilitySnapshot(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            runtimeState = state,
            cliVersion = null,
            protocolDigest = digest,
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "antigravity:${state.name.lowercase()}",
            textInput = no,
            streaming = no,
            functionTools = no,
            webSearch = no,
            structuredOutput = no,
            attachments = no,
            interrupt = no,
            resume = no,
            workspaceRead = no,
            patchProposal = no,
            commandExecution = no,
            approvals = no,
            usageReporting = no,
            verifiedInstallation = false,
        )
    }
}
