package com.kiyori.capability.engines

@JvmInline
value class EngineId(val value: String) {
    init {
        require(value.isNotBlank()) { "EngineId must not be blank" }
    }

    companion object {
        val KIYORI = EngineId("kiyori")
        val CODEX = EngineId("codex")
        val DEEPSEEK_HARNESS = EngineId("deepseek-harness")
        val ANTIGRAVITY = EngineId("antigravity")
    }
}

@JvmInline
value class BindingId(val value: String) {
    init {
        require(value.isNotBlank()) { "BindingId must not be blank" }
    }
}

@JvmInline
value class RuntimeId(val value: String) {
    init {
        require(value.isNotBlank()) { "RuntimeId must not be blank" }
    }

    companion object {
        val BUILTIN_KIYORI = RuntimeId("builtin:kiyori")
        val COMPANION_CODEX = RuntimeId("companion:codex-app-server")
        val LOCAL_DSH_HOST = RuntimeId("local:dsh-host")
        val ACP_ANTIGRAVITY = RuntimeId("acp:antigravity")
        val TEST_PEER = RuntimeId("test:peer")
    }
}

@JvmInline
value class RunId(val value: String) {
    init {
        require(value.isNotBlank()) { "RunId must not be blank" }
    }
}

enum class RuntimeInstallState {
    BUILTIN,
    NOT_INSTALLED,
    VERIFYING,
    READY,
    INCOMPATIBLE_VERSION,
    AUTH_REQUIRED,
    PAUSED,
    FAULTED,
    BINARY_NOT_BUNDLED,
}

enum class SecurityLevel(val rank: Int) {
    L0_TEST_ONLY(0),
    L1_TEXT_ONLY(1),
    L2_SCOPED_PATCHES(2),
    L3_ISOLATED_COMMANDS(3),
    L4_PRIVILEGED_AUTOMATION(4),
}

enum class EvidenceSource {
    STATIC_DECLARATION,
    LOCAL_RUNTIME_HANDSHAKE,
    AUTH_GRANT,
    MODEL_CATALOG,
    VERIFIED_TURN,
}

enum class CapabilityStatus {
    UNKNOWN,
    NEEDS_AUTH,
    AVAILABLE,
    UNSUPPORTED,
    POLICY_DISABLED,
    TRANSIENT_FAILURE,
}

data class CapabilityEvidence(
    val supported: Boolean,
    val source: EvidenceSource,
    val observedAtMillis: Long,
    val stale: Boolean = false,
    val blockReason: BlockCode? = null,
    val status: CapabilityStatus = when {
        supported -> CapabilityStatus.AVAILABLE
        blockReason == BlockCode.GRANT_REQUIRED || blockReason == BlockCode.GRANT_REVOKED -> CapabilityStatus.NEEDS_AUTH
        blockReason != null -> CapabilityStatus.POLICY_DISABLED
        else -> CapabilityStatus.UNSUPPORTED
    },
)

data class CapabilitySnapshot(
    val engineId: EngineId,
    val runtimeId: RuntimeId,
    val runtimeState: RuntimeInstallState,
    val cliVersion: String?,
    val protocolDigest: String?,
    val maxSecurityLevel: SecurityLevel,
    val capabilityRevision: String,
    val textInput: CapabilityEvidence,
    val streaming: CapabilityEvidence,
    val functionTools: CapabilityEvidence,
    val webSearch: CapabilityEvidence,
    val structuredOutput: CapabilityEvidence,
    val attachments: CapabilityEvidence,
    val interrupt: CapabilityEvidence,
    val resume: CapabilityEvidence,
    val workspaceRead: CapabilityEvidence,
    val patchProposal: CapabilityEvidence,
    val commandExecution: CapabilityEvidence,
    val approvals: CapabilityEvidence,
    val usageReporting: CapabilityEvidence,
    val verifiedCombinationKey: String? = null,
    val verifiedInstallation: Boolean = false,
) {
    val isExecutable: Boolean
        get() = runtimeState == RuntimeInstallState.BUILTIN || runtimeState == RuntimeInstallState.READY
}

enum class ProbeMode {
    LOCAL_SNAPSHOT,
    MANUAL_CONNECTIVITY,
    EXPLICIT_MINI_INFERENCE,
}

data class ProbeInput(
    val mode: ProbeMode = ProbeMode.LOCAL_SNAPSHOT,
    val forceRefresh: Boolean = false,
)

data class EngineDescriptor(
    val id: EngineId,
    val runtimeId: RuntimeId,
    val builtIn: Boolean,
    val productionVisible: Boolean,
    val supportsUninstall: Boolean,
    val defaultMaxSecurityLevel: SecurityLevel,
)

data class ResumeRef(
    val threadId: String,
    val workspaceGrantId: String?,
)

data class AdmittedRun(
    val runId: RunId,
    val chatId: String,
    val turnId: Long,
    val promptText: String,
    val plan: TurnPlan,
)

enum class InterruptAckState {
    ACCEPTED_WAITING_TERMINAL,
    ALREADY_TERMINAL,
    NOT_FOUND,
    FAILED,
}

data class InterruptReceipt(
    val runId: RunId,
    val state: InterruptAckState,
    val message: String? = null,
)

enum class ReconcileStatus {
    COMPLETED_RECONCILED,
    STILL_RUNNING,
    INTERRUPTED_RECONCILED,
    FAILED_RECONCILED,
    UNCERTAIN_MANUAL_CHECK,
}

data class ReconcileResult(
    val runId: RunId,
    val status: ReconcileStatus,
    val finalText: String? = null,
    val terminalCode: String? = null,
)

enum class CloseReason {
    USER_STOP,
    IDLE_RECLAIM,
    ACCOUNT_CHANGED,
    AUTH_REVOKED,
    TOKEN_ROTATION,
    HOST_DISCONNECTED,
    APP_BACKGROUND,
    CHAT_DELETED,
}

interface EngineAdapter {
    val descriptor: EngineDescriptor
    val id: EngineId get() = descriptor.id

    suspend fun inspect(input: ProbeInput = ProbeInput()): CapabilitySnapshot

    suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession
}

/**
 * Immutable session identity established on real runtime handshake (§4.2 #1 / S06 / J03).
 * Distinguishes real runtime `hostEpoch` from local `policyRevision` and pins a unique
 * `sessionInstanceId` so late events from an old process can never hijack a newer session.
 */
data class SessionIdentity(
    val sessionInstanceId: String,
    val hostEpoch: Long,
    val runtimeId: RuntimeId,
    val policyRevision: Long = 1L,
)

/**
 * Typed outcome for in-turn steering (`turn/steer`, S10 / §7.1 / C02–C03).
 * Prevents UI from silently falling back to queuing after an unknown/timed-out delivery.
 */
sealed interface SteerOutcome {
    data object Accepted : SteerOutcome
    data class RejectedBeforeSend(val reason: String) : SteerOutcome
    data class RejectedByPeer(val code: String) : SteerOutcome
    data class Unknown(val code: String) : SteerOutcome
    data object StaleDraft : SteerOutcome
}

interface EngineSession {
    /** Real handshake identity once opened (null for legacy/fake sessions without an epoch). */
    val sessionIdentity: SessionIdentity?
        get() = null

    suspend fun start(run: AdmittedRun, sink: EngineEventSink)

    suspend fun interrupt(run: RunId): InterruptReceipt

    suspend fun decide(request: PendingRequestRef, decision: UserDecision)

    suspend fun decideConfirmed(request: PendingRequestRef, decision: UserDecision): DecideOutcome {
        decide(request, decision)
        return DecideOutcome.CONFIRMED
    }

    suspend fun decideInteractionConfirmed(
        request: PendingRequestRef,
        answer: InteractionAnswer,
    ): DecideOutcome {
        val dec = (answer as? InteractionAnswer.Decision)?.decision ?: UserDecision.DECLINE
        return decideConfirmed(request, dec)
    }

    /** Whether this live session supports mid-turn steering (`turn/steer`). */
    val supportsSteer: Boolean
        get() = false

    suspend fun steer(run: RunId, text: String): Boolean = false

    suspend fun steerDetailed(run: RunId, text: String): SteerOutcome =
        if (steer(run, text)) SteerOutcome.Accepted else SteerOutcome.RejectedBeforeSend("STEER_UNSUPPORTED")

    suspend fun compactThread(): Boolean = false

    suspend fun reconcile(run: RunId): ReconcileResult

    suspend fun close(reason: CloseReason)
}
